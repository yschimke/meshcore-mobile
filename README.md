This is a Kotlin Multiplatform client for [MeshCore](https://meshcore.co.uk/) radios targeting Android, Wear OS, Desktop (JVM), and Web (Wasm).

<img height="500" alt="image" src="https://github.com/user-attachments/assets/2b2e1b9c-fee4-4df1-b3ac-58af8938d869" />

<img height="500" alt="image" src="https://github.com/user-attachments/assets/765f49c8-4692-416f-96e7-efd237cae9e4" />

## Project layout

- **Apps:**
  - [`app/`](./app) — Android phone app (`minSdk = 35` / Android 15+; targets modern Android APIs directly without legacy compatibility shims)
  - [`wear/`](./wear) — Wear OS app
  - [`desktop-app/`](./desktop-app) — Desktop (JVM) Compose app
  - [`web-app/`](./web-app) — Browser (Wasm) Compose app and Wasmo package
- **Shared libraries and tools:**
  - [`meshcore-core/`](./meshcore-core), [`meshcore-session/`](./meshcore-session), [`meshcore-data/`](./meshcore-data) — protocol framing, device sessions, and local storage
  - [`meshcore-components/`](./meshcore-components), [`meshcore-mobile/`](./meshcore-mobile) — shared Compose UI components and screens
  - `meshcore-transport-{ble,tcp,usb,webserial}` — BLE, TCP, USB serial, and Web Serial transports
  - [`meshcore-cli/`](./meshcore-cli), [`meshcore-tui/`](./meshcore-tui), [`meshcore-grpc-service/`](./meshcore-grpc-service) — CLI, terminal UI, and gRPC bridge

## Building and testing

Requires JDK 21 (configured in [`gradle/gradle-daemon-jvm.properties`](./gradle/gradle-daemon-jvm.properties)).

- Build debug Android and Wear APKs:
  ```shell
  ./gradlew assembleDebug
  ```
- Run the Desktop (JVM) app:
  ```shell
  ./gradlew :desktop-app:run
  ```
- Run tests, Android lint, and formatting checks (matching CI):
  ```shell
  ./gradlew test lintDebug ktfmtCheck
  ```

---

## Design parity

UI screens are checked against their design references with
[design-parity](https://github.com/yschimke/design-parity). The design intent is
committed as HTML under [`design/`](./design); see
[`docs/design-parity.md`](./docs/design-parity.md) for how it works.

The rendered artifacts (reference | candidate | diff `report.html` triptychs and
the candidate bundle) are **not committed** — they're regenerated on every push
to `main` by [`.github/workflows/design-parity.yml`](./.github/workflows/design-parity.yml)
and published to the
[**`design-parity/main`**](https://github.com/yschimke/meshcore-mobile-out/tree/design-parity/main)
branch of the public output repository
[`yschimke/meshcore-mobile-out`](https://github.com/yschimke/meshcore-mobile-out),
which always reflects the current parity state of `main`. Every other generated
branch (`compose-preview/*` render baselines and PR renders,
`design-artifacts/meshcore-mobile`) lives there too, so this repository's
history only carries source.

---

Learn more about [Kotlin Multiplatform](https://www.jetbrains.com/help/kotlin-multiplatform-dev/get-started.html)…

### Desktop downloads

Release tags publish desktop installers to [GitHub Releases](https://github.com/yschimke/meshcore-mobile/releases): Linux x64 (`.deb`), Windows x64 (`.msi`), and macOS on Apple silicon (`.dmg`; Intel Macs are not supported). Each installer bundles Java; a separate Java installation is unnecessary. Installers are currently unsigned and macOS builds are not notarized.

Desktop installer checks run on pull requests and retain their packages as workflow artifacts. The **Desktop installers** workflow can also build any ref without publishing, or rebuild an existing release by supplying its tag. Manual builds stay build-only unless **publish** is explicitly selected; automated tagged releases publish all platforms. Release assets include SHA-256 checksums, and their filenames identify the application version and architecture. Installer metadata offsets the semantic major version by one to satisfy macOS packaging requirements while keeping upgrades monotonic.

On Arch Linux, install from the project's pacman repository, which each release carries as assets
(`Server = https://github.com/yschimke/meshcore-mobile/releases/latest/download`), so `pacman -Syu`
keeps it up to date: see [docs/desktop-linux.md](docs/desktop-linux.md).

Local packaging: `./gradlew :desktop-app:packageDistributionForCurrentOS`. Override the app version with `-PdesktopVersion=0.1.0`.

### Web app

The production Wasm app is deployed by **Wasm website** to [GitHub Pages](https://yschimke.github.io/meshcore-mobile/). Pull requests build the same production distribution and exercise browser flows before deployment. Existing documentation remains available alongside the app.

Local build: `./gradlew :web-app:wasmJsBrowserDistribution`. Serve `web-app/build/dist/wasmJs/productionExecutable` over HTTP on localhost or over HTTPS; opening `index.html` directly from disk does not work.

MeshCore connects directly to USB companion radios through Web Serial at 115200 baud, using the same framing as Android USB. Use desktop Chrome or Edge and choose a port when prompted. Firefox and Safari can load the UI but do not provide Web Serial. Raw TCP sockets, Android BLE permissions and persistent message storage are not available in the browser. Browser typography uses platform font families.

The same build is also packaged as a [Wasmo](https://github.com/wasmcomputercompany/wasmo) app: `./gradlew :web-app:wasmoApp`, published with each release at `https://github.com/yschimke/meshcore-mobile/releases/latest/download/meshcore.wasmo`. See [MeshCore as a Wasmo app](docs/wasmo-app.md).

Browser checks: `python -m pip install playwright==1.62.0`, `python -m playwright install chromium`, then `python scripts/test-wasm-browser.py web-app/build/dist/wasmJs/productionExecutable`. Set `CHROMIUM_PATH` to use an existing Chromium installation.

Android internal-track releases, store listings, and Firebase setup are documented in
[Play publishing](docs/play-publishing.md). How the app trims memory and how its release
memory budgets were sized: [Memory budgets](docs/memory-budgets.md).
