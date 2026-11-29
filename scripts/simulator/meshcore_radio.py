"""A fake MeshCore companion radio, played over the simulator's BLE peripheral support.

The radio is described by a JSON file (see devices/meshcore-*.json): advertisement, self info,
contacts, channels and an inbox of queued messages. `attach(sim)` advertises it and answers each
frame the app writes to the Nordic UART RX characteristic with notifications on TX, so the app's
real Kable/MeshCoreClient code runs the whole handshake, contact and channel sync, and messaging.
The Bluetooth side is android_simulator's GattPeripheral; this file is only the protocol.

Every frame the radio receives is kept in `radio.received` (decoded command name + hex) so tests
can assert on what the app actually sent.
"""
import json
import struct
import time

from android_simulator import Characteristic, GattPeripheral

SERVICE = "6e400001-b5a3-f393-e0a9-e50e24dcca9e"
RX = "6e400002-b5a3-f393-e0a9-e50e24dcca9e"  # app -> radio (write)
TX = "6e400003-b5a3-f393-e0a9-e50e24dcca9e"  # radio -> app (notify)

CMD = {0x01: "AppStart", 0x02: "SendTextMessage", 0x03: "SendChannelTextMessage",
       0x04: "GetContacts", 0x05: "GetDeviceTime", 0x06: "SetDeviceTime", 0x07: "SendSelfAdvert",
       0x08: "SetAdvertName", 0x09: "AddUpdateContact", 0x0A: "SyncNextMessage",
       0x0B: "SetRadioParams", 0x0C: "SetRadioTxPower", 0x0D: "ResetPath", 0x0E: "SetAdvertLatLon",
       0x0F: "RemoveContact", 0x13: "Reboot", 0x14: "GetBatteryAndStorage", 0x16: "DeviceQuery",
       0x1A: "SendLogin", 0x1E: "GetContactByKey", 0x1F: "GetChannel", 0x20: "SetChannel",
       0x39: "GetRadioSettings"}


def _cstr(s, size=None):
    b = s.encode()
    if size is None:
        return b + b"\0"
    return b[: size - 1].ljust(size, b"\0")


def _key(hexkey):
    b = bytes.fromhex(hexkey)
    assert len(b) == 32, "public keys are 32 bytes (64 hex)"
    return b


class MeshCoreRadio:
    def __init__(self, spec):
        self.spec = spec
        self.address = spec["address"]
        self.received = []  # [(name, hex)]
        self.inbox = list(spec.get("inbox", []))
        self.channels = {c["index"]: c for c in spec.get("channels", [])}
        self.self_info = dict(spec["self"])
        self.peripheral = None
        self.ack = 0x1000

    @classmethod
    def load(cls, path):
        with open(path) as f:
            return cls(json.load(f))

    # -- simulator wiring ------------------------------------------------------------------
    def attach(self, sim, device=None):
        """Advertises the radio to [sim] (a paired run's [device]) and answers the app's frames."""
        self.peripheral = GattPeripheral(
            sim,
            self.address,
            self.spec["name"],
            rssi=self.spec.get("rssi", -60),
            services={SERVICE: [Characteristic(RX, "write", "writeNoResponse"),
                                Characteristic(TX, "notify")]},
            device=device,
        )
        self.peripheral.on_write(RX, self._handle, reply_on=TX)
        self.peripheral.advertise()
        return self

    def notify(self, frame: bytes):
        return self.peripheral.notify(TX, frame)

    def push_message(self, msg):
        """Queue a message and tell the app (MessagesWaiting push), as a radio does on receive."""
        self.inbox.append(msg)
        self.notify(bytes([0x83]))

    # -- protocol --------------------------------------------------------------------------
    def _handle(self, frame):
        code = frame[0]
        self.received.append((CMD.get(code, f"0x{code:02x}"), frame.hex()))
        return list(self.reply(code, frame[1:]))

    def reply(self, code, body):
        s = self.self_info
        if code == 0x01:  # AppStart -> SelfInfo
            radio = s.get("radio", {})
            yield (bytes([0x05, s.get("advType", 1), s.get("txPower", 22), s.get("maxPower", 22)])
                   + _key(s["publicKey"])
                   + struct.pack("<ii", int(s.get("lat", 0) * 1e6), int(s.get("lon", 0) * 1e6))
                   + bytes([0, 0, 0, 0])
                   + struct.pack("<ii", radio.get("freq", 869525000), radio.get("bw", 250000))
                   + bytes([radio.get("sf", 11), radio.get("cr", 5)])
                   + _cstr(s["name"]))
        elif code == 0x16:  # DeviceQuery -> DeviceInfo
            d = self.spec.get("device", {})
            yield bytes([0x0D, d.get("protocol", 3), d.get("maxContacts", 100) // 2,
                         d.get("maxChannels", 8)])
        elif code == 0x14:  # battery
            b = self.spec.get("battery", {})
            yield bytes([0x0C]) + struct.pack("<HII", b.get("mv", 4050), b.get("usedKb", 128),
                                              b.get("totalKb", 1024))
        elif code == 0x39:
            radio = s.get("radio", {})
            yield bytes([0x19]) + struct.pack("<ii", radio.get("freq", 869525000),
                                              radio.get("bw", 250000)) + bytes(
                [radio.get("sf", 11), radio.get("cr", 5)])
        elif code == 0x05:
            yield bytes([0x09]) + struct.pack("<I", int(time.time()))
        elif code == 0x04:  # contacts
            yield bytes([0x02]) + struct.pack("<I", len(self.spec.get("contacts", [])))
            now = int(time.time())
            for c in self.spec.get("contacts", []):
                path = bytes.fromhex(c.get("path", ""))
                yield (bytes([0x03]) + _key(c["publicKey"])
                       + bytes([c.get("type", 1), c.get("flags", 0),
                                len(path) if path else 0xFF])
                       + path.ljust(64, b"\0") + _cstr(c["name"], 32)
                       + struct.pack("<Iii", c.get("lastAdvert", now - 600),
                                     int(c.get("lat", 0) * 1e6), int(c.get("lon", 0) * 1e6))
                       + struct.pack("<I", now))
            yield bytes([0x04]) + struct.pack("<I", now)
        elif code == 0x1F:  # GetChannel
            idx = body[0]
            c = self.channels.get(idx)
            if c is None:
                yield bytes([0x12, idx]) + bytes(48)
            else:
                yield bytes([0x12, idx]) + _cstr(c["name"], 32) + bytes.fromhex(
                    c.get("psk", "00" * 16)).ljust(16, b"\0")
        elif code == 0x20:  # SetChannel
            idx = body[0]
            name = body[1:33].split(b"\0")[0].decode()
            self.channels[idx] = {"index": idx, "name": name, "psk": body[33:49].hex()}
            yield bytes([0x00])
        elif code == 0x0A:  # SyncNextMessage
            if not self.inbox:
                yield bytes([0x0A])
                return
            m = self.inbox.pop(0)
            ts = int(m.get("ts", time.time()))
            if m["type"] == "channel":
                yield (bytes([0x11, m.get("snr", 20) & 0xFF, 0, 0, m["channel"],
                              m.get("pathLen", 0), 0]) + struct.pack("<I", ts)
                       + _cstr(m["text"]))
            else:
                sender = next(c for c in self.spec["contacts"] if c["name"] == m["from"])
                yield (bytes([0x10, m.get("snr", 20) & 0xFF, 0, 0])
                       + _key(sender["publicKey"])[:6]
                       + bytes([m.get("pathLen", 0), 0]) + struct.pack("<I", ts)
                       + _cstr(m["text"]))
        elif code in (0x02, 0x03):  # send text -> Sent, then SendConfirmed a moment later
            self.ack += 1
            yield bytes([0x06, 0 if code == 0x02 else 1]) + struct.pack("<iI", self.ack, 5000)
            if code == 0x02:
                yield bytes([0x82]) + struct.pack("<iI", self.ack, 850)
        elif code == 0x08:
            self.self_info["name"] = body.split(b"\0")[0].decode()
            yield bytes([0x00])
        elif code == 0x1A:  # login: password from spec, per contact
            key = body[:32].hex()
            pw = body[32:].split(b"\0")[0].decode()
            c = next((c for c in self.spec.get("contacts", []) if c["publicKey"] == key), {})
            ok = c.get("password") == pw
            yield bytes([0x00])
            yield bytes([0x85 if ok else 0x86, 0]) + bytes.fromhex(key)[:6]
        else:  # SetDeviceTime, adverts, radio params, reboot...: acknowledge
            yield bytes([0x00])


if __name__ == "__main__":
    # As a peer: the simulator starts this from a fixture (fixtures/companion.yaml), sends it the
    # radio's GATT events on stdin and runs the commands it writes on stdout, so a manual run or
    # any test pairs with the radio without playing it.
    import sys

    from android_simulator import Simulator

    radio = MeshCoreRadio.load(sys.argv[1] if len(sys.argv) > 1 else "devices/meshcore-companion.json")
    sim = Simulator.peer()
    radio.attach(sim)
    print(f"{radio.spec['name']} ({radio.address}) is advertising")
    sim.serve()
