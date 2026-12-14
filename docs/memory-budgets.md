# Memory budgets

Android 17 QPR2 (SDK 37.2) lets an app declare soft memory budgets per process state, and calls
it back when it goes over. This page covers what the app holds in memory, how it trims, the
budgets the release builds declare, and how they were sized.

## What runs in which state

The phone app is one process (no component sets `android:process`), so one **package** budget
covers everything: the UI, the radio link, widgets, workers and bound services.

| Surface | Runs as | Budget that applies |
| --- | --- | --- |
| UI (`MainActivity`) | top | foreground: no clause, unconstrained |
| Radio link (`MeshcoreConnectionService`, `connectedDevice` FGS) | foreground service | **perceptible** |
| `PeriodicRefreshWorker` (battery every 15 min, only while connected) | job, but the FGS is up | perceptible |
| Widget (`DeviceInfoWidgetReceiver`), companion presence, App Functions, gRPC binder, Wear Data Layer service | receiver / bound service | background (perceptible while connected) |
| Cached after Home with no connection | cached | **background** |

The radio link is the case that matters. While a radio is connected the FGS keeps the process
perceptible, with the UI's Compose state still resident after Home, and the radio keeps pushing
messages that are parsed, persisted to Room and shown in notifications and the widget.

## What the app holds, and what frees it

| Held | Bound | Freed by |
| --- | --- | --- |
| SQLite page cache (Room, `meshcore.db`) | SQLite's default cache per connection | `SQLiteDatabase.releaseMemory()` and `PRAGMA shrink_memory` on Room's writer connection (`MeshcoreRepository.releaseMemory`) |
| Live client state (`MeshCoreClient`: contacts, channels, received messages) | contacts by the radio (≤ 510); the last 1,000 received messages per contact or channel (`MAX_RECEIVED_MESSAGES_PER_CONVERSATION`) | Nothing: it lives as long as the connection. Room persists every message, and the Android UI reads Room. |
| Compose UI | the screens on the back stack | the system, once the activity is destroyed |

There are no image or document caches to drop. `MeshcoreMemory` turns memory signals into one
release (SQLite) and leaves the rest to ART's GC:

| Signal | Action |
| --- | --- |
| `UI_HIDDEN` (20) and up, `RUNNING_LOW` (10), `RUNNING_CRITICAL` (15), `onLowMemory` | release |
| Package or process over budget (37.2+) | the same release, at most once per 30 s across both scopes (`OverBudgetReleaseGate`); every callback is still reported |
| Startup | `ApplicationExitInfo` memory-limiter, anomaly and low-memory exits are logged once each |

Reports go to logcat (`MeshcoreMemory`) and, in Firebase builds, Analytics:
`memory_over_budget` (`scope`, `count`, `usage_mb`, `peak_usage_mb`, `budget_mb`, `window_s`,
backed off from 60 s to 30 min per scope, reset after 10 quiet minutes) and
`process_exit_memory`.

### Package, not process

A `<memory-budget>` under `<application>` is the **package** budget: the UID cgroup's
`memory.high`, reported by `getPackageBudgetBytes`. `getProcessBudgetBytes` stays unset. Only the
package listener hears it. `MeshcoreMemory` registers both listeners, on its own `HandlerThread`
(registration is posted onto that looper inside `runCatching`, so a failure leaves the app without
that listener rather than killing the thread); the process listener covers runtime budgets and
`am memory-limiter manual -p`.

Budgets are soft: over budget, the system reclaims and swaps; it does not kill. An undersized
budget shows up as anonymous refaults, CPU and slower resumes, not as exits.

## Budgets

| Module | Perceptible | Background | Basis |
| --- | --- | --- | --- |
| `:app` (phone) | **112 MB** (was 96) | **80 MB** (was 64) | Calibrated, below |
| `:wear` | 64 MB | 48 MB | Not calibrated: the Wear OS 7.1 emulator runs with the limiter off |

Debug builds declare none: `src/release/AndroidManifest.xml` only merges into release.

### Phone calibration (Android 18 Beta 1 emulator, December 2026)

One release build per candidate (both clauses set to the candidate, signed with the debug key so
it installs over the same data), three runs each, interleaved. The fake radio
(`meshcore_tcp_radio.py`, below) holds 300 contacts and queues 150 messages per run, on top of
3,000+ already in Room, and pushes a live channel message every 2 s.

- **Connected** (perceptible): connect over TCP, open Public, scroll its history, Back, Home.
  The FGS keeps the process perceptible; hold 45 s with live messages, then warm resume.
- **Disconnected** (background): the same, but disconnect before Home, then
  `am send-trim-memory BACKGROUND`; hold 30 s, then resume.

Memory is the UID cgroup's `memory.current` (the package budget's cgroup), anonymous refaults are
`workingset_refault_anon` over the hold, CPU is the process's `utime + stime` in ticks.

| Budget | Connected: resident after Home | swap | anon refaults | CPU ticks | warm resume |
| --- | --- | --- | --- | --- | --- |
| none | 78 · 88 · 91 MB | 0 | 0 | 10–11 | 41–72 ms |
| 48 | 33 · 46 · 46 MB | 19–38 MB | 168–652 | 11–18 | 73–282 ms |
| 64 | 61 · 62 · 61 MB | 8–9 MB | 178–405 | 10–12 | 52–117 ms |
| 80 | 77 · 77 · 77 MB | 0 | 0 | 9–10 | 46–55 ms |
| 96 | 83 · 77 · 88 MB | 0 | 0 | 9–10 | 41–45 ms |
| 112 | 87 · 89 · 81 MB | 0 | 0 | 9–10 | 48–64 ms |

| Budget | Disconnected: resident after Home | swap | anon refaults |
| --- | --- | --- | --- |
| none | 51 · 65 · 59 MB | 0 | 0 |
| 48 | 33 · 36 · 31 MB | 6–7 MB | 52–292 |
| 64 | 37 · 38 · 55 MB | 0–5 MB | 0–362 |
| 80 | 53 · 42 · 40 MB | 0 | 0–10 |
| 96 | 52 · 56 · 50 MB | 0 | 0 |
| 112 | 57 · 60 · 56 MB | 0 | 0 |

Disconnected CPU stayed at 0–2 ticks at every size, and its warm resume (370–680 ms) is a
relaunch of the scanner screen at every size, so neither tells the sizes apart.

**Result.** Connected, the knee is about 80 MB, but the unbudgeted working set drifts up to
92 MB as the database grows and with a conversation's history on screen: the activity stays
alive behind the FGS, and the system sends no `UI_HIDDEN`. With the guide's 10–20% headroom over
92 MB, perceptible is **112 MB**. The 96 MB it replaces left about 4%. Disconnected, the app
settles at 51–65 MB; 64 MB refaulted, 80 MB didn't, so background is **80 MB**. No run was
killed at any size; at 48 and 64 MB the cost was swap, refaults and slower resumes.

**Message volume doesn't grow it.** A 10-minute connected soak with no budget, one live message
every 0.1 s (about 6,000 messages, Room going from 9,900 to 15,900 rows), stayed flat at
67–74 MB. `MeshCoreClient` keeps every received message in memory for the connection's
lifetime (now capped at 1,000 per conversation), and at this volume that is noise beside the UI
and runtime.

**What a release frees.** Connected and after Home, a forced `RUNNING_CRITICAL` release
(SQLite) took 74.1 MB to 73.1 MB. There are no bigger caches to drop, so an extra release on
`onStop` while the FGS runs isn't worth its writer-lock contention.

### Not measured

- The watch: the Wear OS emulator's limiter is off, and the watch has no analytics sink for
  over-budget or exit reports.
- A real radio over BLE (Kable, GATT and notifications) rather than TCP, and longer sessions
  than 10 minutes.
- The gRPC binder service and the Wear Data Layer service starting the app in the background:
  they need a client app or a paired watch.

**Background cold starts.** Measured with no budget, from a stopped app with no connection and
the widget pinned, three runs each. The `WIDGET_REFRESH` broadcast to `DeviceInfoWidgetReceiver`
peaked at 36–37 MB. An App Functions call (`getRecentMessages`, via `cmd app_function`) peaked at
35–36 MB and settled at 20 MB. Neither reconnected to the radio, and both stay under half of the
80 MB background budget.
- `OverBudgetEvent` (API 38) graded handling: no API 38 SDK to compile against yet. The `Long`
  callback fires on the Android 18 Beta 1 image.

## One process, not a `:radio` split

**Decision: keep one process.** Measured in December 2026 on the same emulator, with release
builds and no budget, connected over the fake TCP radio. Each run scrolled Public's history, then
Home and a 60 s hold with a live message every 2 s. Three configurations:

- **Single:** today's app. The FGS keeps the one process perceptible, and the conversation screen
  stays resident.
- **Split:** a throwaway build with `MeshcoreConnectionService` in `android:process=":radio"`.
  The FGS only holds the notification; the connection (`AppConnectionController`,
  `MeshCoreClient`, the transport, the Room writes) is an app-graph singleton and stays in the
  main process.
- **No UI:** single process with "Don't keep activities" on, so Home destroys the activity. This
  estimates what a real radio-only process would hold.

| Config | UID cgroup peak / end | Main process cgroup · PSS | `:radio` cgroup · PSS | Main procState | Messages in 60 s |
| --- | --- | --- | --- | --- | --- |
| Single | 97/96 · 87/87 · 86/86 MB | 83 · 89, 68 · 73, 67 · 73 MB | n/a | 4 (FGS) | 30–32 |
| Split | 93/89 · 94/89 · 99/94 MB | 61 · 64, 62 · 65, 66 · 69 MB | 8 · 13 MB | **15 (cached)** | 31 |
| No UI | 90/90 · 96/96 · 99/99 MB | 71 · 77, 77 · 82, 80 · 86 MB | n/a | 4 (FGS) | 30–31 |

The UID cgroup also carries file cache charged by earlier pids, so it reads above the sum of the
per-process figures.

- **The budget is per package.** One UID `memory.high` covers every process. The `:radio`
  process added 8 MB of cgroup charge (13 MB PSS) for a second ART runtime and
  `MeshcoreApp.onCreate` (DI graph, Room, widget bridge), just to hold a notification. The
  package total didn't go down.
- **There's no UI share to reclaim.** Destroying the activity behind the FGS left 71–80 MB,
  against 67–83 MB with the screen resident: no saving beyond run-to-run noise. The app has no
  image or map caches, and loaded classes and the runtime stay either way.
- **Moving only the service breaks the link's protection.** In the split build, the main
  process holding the socket drops to cached (procState 15) and can be frozen or killed. A real
  split moves the client, transport and Room writes into `:radio` (about 71–80 MB) and leaves the
  UI as a second process under the same budget.
- **A real split costs.** A UI ↔ radio API: the gRPC binder service covers status, contacts,
  channels, sending and message streams, but not connect, scan, login or radio settings. Room
  multi-instance invalidation (not enabled today) and a multi-process DataStore. Gating
  `MeshcoreApp.onCreate` by process. Per-process `<processes>` budget clauses (AGP 9.5). And
  over-budget listeners in each process reporting against one package budget.

**What would change it:** a heavy UI (a node map, image attachments) that makes the reclaimable
UI share tens of MB rather than nothing; field reports of the connected process being killed or swapping at 112 MB;
or per-process budgets that give a lean radio process its own allowance.

## Calibrating

`scripts/simulator/meshcore_tcp_radio.py` serves the simulator's fake companion radio over TCP,
so an emulator with no BLE radio can run the real connection, sync and FGS:

```bash
python3 scripts/simulator/meshcore_tcp_radio.py --port 5000 --contacts 300 --messages 3000 --push-every 2
adb reverse tcp:5000 tcp:5000
```

In the app, turn on developer mode (tap **Settings → Version** seven times), then **TCP**,
host `127.0.0.1`, port `5000`, **Connect**. Loopback avoids Android 17's local-network
permission, which the app doesn't declare.

Measure a release build (it merges `src/release/AndroidManifest.xml`; sign it with the debug key
to install over a run's data) on the `android-38.0-beta1` image: the stable `android-37.2` image
(rev 7) doesn't enforce perceptible or background clauses. With `adb root`:

```bash
PID=$(adb shell pidof ee.schimke.meshed)
CG=/sys/fs/cgroup$(adb shell "sed -n 's/^0:://p' /proc/$PID/cgroup")
UCG=${CG%/pid_*}   # the UID cgroup: where the package budget is memory.high
adb shell "cat $UCG/memory.current $UCG/memory.high $UCG/memory.swap.current"
adb shell "grep -E '^workingset_refault_anon ' $UCG/memory.stat; cat $UCG/memory.events"
adb logcat -s MeshcoreMemory MemoryLimiter
```

Per the Android budgets guide: find the knee (where refaults and CPU climb), add 10–20%
headroom, and accept at most about 5% extra CPU and 15% slower warm resume.
