# Simulator tests: a fake companion radio over simulated BLE

These scripts run the real debug APK in
[android-simulator](https://github.com/yschimke/android-simulator) and pair it with a **fake
MeshCore companion radio**. The app's own Kable, `BleTransport` and `MeshCoreClient` code runs
the whole flow: scan, connect, GATT, MTU, notify subscription, then the companion protocol. No
phone, emulator or radio is needed.

```
app (Kable) ──GATT write 6e400002──▶ simulator ──"gatt" event──▶ meshcore_radio.py
app (Kable) ◀─notify 6e400003────── simulator ◀─"bluetooth notify"─ meshcore_radio.py
```

| File | What it is |
| --- | --- |
| `devices/*.json` | Reusable device definitions: advertisement (address, name, RSSI), `self` info (name, key, radio params), battery, contacts (with room/repeater passwords), channels, and an `inbox` of queued messages. |
| `meshcore_radio.py` | The radio's protocol: it answers each frame the app writes (AppStart → SelfInfo, contacts, channels, SyncNextMessage, Sent + SendConfirmed, login…), records every frame in `radio.received`, and can `push_message()` at any time. The Bluetooth side (advertising the Nordic UART service, write dispatch, notifications) is the simulator client's `GattPeripheral`. |
| `fixtures/companion.yaml` | A device fixture that runs `meshcore_radio.py` as a simulator **peer**, so any run of the app has the radio in range without a test playing it. |
| `meshcore_tcp_radio.py` | The same radio served over TCP (the app's TCP transport, stream framing), for emulators with no BLE: `adb reverse tcp:5000 tcp:5000`, then TCP to `127.0.0.1:5000` (developer mode). `--contacts`/`--messages` generate a busy mesh; `--push-every` keeps live messages coming. Used to calibrate the [memory budgets](../../docs/memory-budgets.md). |
| `pair_companion_test.py` | The end-to-end test. It writes screenshots and `report.json` (checks, findings, every frame the app sent, the events). With `--pair`, it also checks that the watch reaches the phone over the Data Layer. |

## Run

The scripts use the simulator's Python client,
[`android_simulator`](https://github.com/yschimke/android-simulator/tree/main/clients/python)
(standard library only):

```bash
pip install "git+https://github.com/yschimke/android-simulator#subdirectory=clients/python"
./gradlew :app:assembleDebug :wear:assembleDebug
export ANDROID_HOME=...                      # an SDK with a platforms/android-3x android.jar
export COMPOSE_PREVIEW_SIMULATOR_JAVA=...    # a JDK 21+
export SIM_CLI=/path/to/android-simulator    # optional; else android-simulator on the PATH, else compose-preview
python3 scripts/simulator/pair_companion_test.py app/build/outputs/apk/debug/app-debug.apk
# with the watch app paired over the simulated Data Layer:
python3 scripts/simulator/pair_companion_test.py app/build/outputs/apk/debug/app-debug.apk \
  --pair wear/build/outputs/apk/debug/wear-debug.apk
```

It needs a simulator that declares the Bluetooth LE system feature. Without it, Kable fails
to connect with "Bluetooth not supported", though the scan works.

### In CI

`.github/workflows/simulator.yml` runs `pair_companion_test.py` on pull requests that touch the
app, its libraries, the build or these scripts, through android-simulator's
[reusable workflow](https://github.com/yschimke/android-simulator/blob/main/docs/TESTING.md#in-ci-the-reusable-workflow)
(`simulator-tests.yml`). It installs the `version` release of android-simulator (its `.tar.gz`,
cached by version) and the Python client from the same release tag, and uploads `build/simulator/`
(screenshots, `report.json`, the simulator's log) and the simulator's artifacts as the
`simulator-report` artifact. Bump the workflow's `@v…` ref and its `version` together to pick up
simulator fixes. It needs 0.7.0 or later, the first release with the reusable workflow.

## A manual run with the radio in range

`meshcore_radio.py` also runs as a simulator
[peer](https://github.com/yschimke/android-simulator/blob/main/docs/SIMULATOR.md#peers): the
simulator starts it, sends it the radio's GATT events and runs the notifications it answers with.
The fixture starts it, so the app pairs with the radio in a run nobody scripts:

```bash
android-simulator app/build/outputs/apk/debug/app-debug.apk --state scripts/simulator/fixtures/companion.yaml
```

Tap **BLE**, then **Connect** on MeshCore-SIM1: the handshake reaches SimNode, and its contacts,
room, repeater and queued message sync. The peer imports `android_simulator`, so install it (above)
or put the simulator's `clients/python` on `PYTHONPATH`. A test can use the same fixture with
`Simulator(..., state=["scripts/simulator/fixtures/companion.yaml"])` and only drive the UI.

## Writing another scenario

Copy a device file to change what the radio holds: an empty radio for first-run flows, many
contacts for scrolling, wrong room passwords, and so on. For behaviour, drive the radio from
Python:

```python
radio = MeshCoreRadio.load("devices/meshcore-companion.json").attach(sim)   # a GattPeripheral underneath
radio.push_message({"type": "channel", "channel": 0, "text": "hello"})   # arrives now
sim.cmd("bluetooth", op="disconnect", address=radio.address)             # link drops
sim.cmd("bluetooth", op="remove", address=radio.address)                 # out of range
assert ("SendTextMessage", ...) in radio.received                         # what the app sent
```

Several radios can be in range at once, each with its own address.
