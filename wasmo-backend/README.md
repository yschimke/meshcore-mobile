# MeshCore's server side on Wasmo

The list of radios, shared by an owner's browsers. It serves the [Wasmo app](../docs/wasmo-app.md) at
`/api/wasmo/v1/`, called by `web-app/wasmo/meshcore-backend.js`. Without it the web app
keeps everything in the browser.

It is an ordinary Wasmo app: `MeshcoreBackend` implements Wasmo's `Wasmo.Guest` and uses only
Wasmo's own interfaces. The common code has no Java in it, and CI compiles it for `wasmWasi`, so it
can become the archive's `app.wasm` once Wasmo runs those. Until then the
[yschimke/wasmo](https://github.com/yschimke/wasmo) fork compiles these sources into its server from a
pinned commit of this repository, for the install named `meshcore`. A change here therefore reaches a
server only after that fork updates its pin.

## Building

Wasmo doesn't publish its app interfaces, so this is a separate Gradle build that compiles against
a checkout of Wasmo, unmodified, at the commit in [`wasmo-commit.txt`](wasmo-commit.txt). It needs a JDK 25,
[`wkg`](https://github.com/bytecodealliance/wasm-pkg-tools), and for the tests a PostgreSQL on
`localhost` with user `postgres` and password `password`.

```
git clone https://github.com/wasmcomputercompany/wasmo ../wasmo
git -C ../wasmo checkout "$(cat wasmo-backend/wasmo-commit.txt)"
./gradlew -p wasmo-backend -PwasmoDir="$(realpath ../wasmo)" ktfmtCheck jvmTest compileKotlinWasmWasi
```

## Saved data

Existing installs were made by the shared service this came from, so the `wasmo_services_*` tables
and their version numbers must stay as they are. The next schema change is version 4.
