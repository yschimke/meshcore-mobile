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
