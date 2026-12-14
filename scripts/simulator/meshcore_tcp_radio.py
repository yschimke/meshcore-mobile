#!/usr/bin/env python3
"""The fake companion radio (meshcore_radio.py) served over TCP, for emulators with no BLE.

The app's TCP transport speaks the companion protocol with the stream framing shared with USB
(0x3C + u16le length + payload app -> radio, 0x3E + ... radio -> app). This serves one radio on a
port, so an emulator reaches it through `adb reverse` and the app connects to 127.0.0.1 (loopback,
so Android 17's local-network permission doesn't apply):

  python3 scripts/simulator/meshcore_tcp_radio.py --port 5000 --contacts 300 --messages 3000 \
      --push-every 2
  adb reverse tcp:5000 tcp:5000      # then connect to 127.0.0.1:5000 over TCP in the app

With --contacts/--messages it generates a radio of that size (deterministic, from --seed) instead
of loading --device: a busy mesh, with most of the inbox on public channels and the rest as direct
messages from the generated contacts. --push-every N pushes one new message every N seconds while
the app is connected, as a radio does on receive, so background runs keep the app working.
docs/memory-budgets.md uses it to calibrate the release memory budgets.
"""
import argparse
import os
import random
import socket
import struct
import sys
import threading
import time
import types

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
try:
    import android_simulator  # noqa: F401
except ImportError:  # meshcore_radio only needs it for BLE; stub it for TCP.
    stub = types.ModuleType("android_simulator")
    stub.Characteristic = stub.GattPeripheral = None
    sys.modules["android_simulator"] = stub
from meshcore_radio import MeshCoreRadio  # noqa: E402

WORDS = ("copy", "anyone", "on", "the", "hill", "repeater", "signal", "good", "weak", "testing",
         "relay", "path", "back", "home", "see", "you", "at", "the", "meetup", "tonight", "snr",
         "battery", "solar", "node", "north", "south", "antenna", "upgrade", "firmware", "flood")


def generate(contacts, messages, seed):
    rng = random.Random(seed)
    now = int(time.time())
    people = []
    for i in range(contacts):
        kind = 1 if i % 10 < 7 else (2 if i % 10 < 9 else 3)  # chat, repeater, room
        people.append({
            "name": f"{('Node', 'Rptr', 'Room')[kind - 1]}-{i:03d}",
            "type": kind,
            "publicKey": rng.randbytes(32).hex(),
            "path": rng.randbytes(rng.randint(0, 6)).hex(),
            "lastAdvert": now - rng.randint(0, 7 * 86400),
            "lat": 51.5 + rng.uniform(-0.3, 0.3),
            "lon": -0.12 + rng.uniform(-0.5, 0.5),
        })
    chats = [c for c in people if c["type"] == 1] or [None]
    inbox = []
    for i in range(messages):
        text = " ".join(rng.choice(WORDS) for _ in range(rng.randint(3, 24)))
        ts = now - (messages - i) * 30
        if i % 5:  # four in five on channels
            inbox.append({"type": "channel", "channel": rng.choice((0, 0, 0, 1, 2)), "text": text,
                          "ts": ts, "snr": rng.randint(-10, 40)})
        elif chats[0] is not None:
            inbox.append({"type": "direct", "from": rng.choice(chats)["name"], "text": text,
                          "ts": ts, "snr": rng.randint(-10, 40)})
    return {
        "address": "C0:FF:EE:00:00:01",
        "name": "MeshCore-TCP",
        "self": {"name": "CalNode", "publicKey": rng.randbytes(32).hex(), "lat": 51.5,
                 "lon": -0.12, "txPower": 22, "maxPower": 22,
                 "radio": {"freq": 869525000, "bw": 250000, "sf": 11, "cr": 5}},
        "device": {"protocol": 3, "maxContacts": 510, "maxChannels": 8},
        "battery": {"mv": 3980, "usedKb": 220, "totalKb": 1024},
        "contacts": people,
        "channels": [{"index": 0, "name": "Public", "psk": "8b3387e9c5cdea6ac9e5edbaa115cd72"},
                     {"index": 1, "name": "#local", "psk": rng.randbytes(16).hex()},
                     {"index": 2, "name": "#emergency", "psk": rng.randbytes(16).hex()}],
        "inbox": inbox,
    }


def frame(payload):
    return bytes([0x3E]) + struct.pack("<H", len(payload)) + payload


def serve_client(conn, radio, push_every, rng):
    lock = threading.Lock()
    alive = [True]

    def send(payload):
        with lock:
            conn.sendall(frame(payload))

    def pusher():
        n = 0
        while alive[0]:
            time.sleep(push_every)
            n += 1
            text = " ".join(rng.choice(WORDS) for _ in range(rng.randint(3, 24)))
            radio.inbox.append({"type": "channel", "channel": 0, "text": f"live {n}: {text}"})
            try:
                send(bytes([0x83]))  # MessagesWaiting
            except OSError:
                return

    if push_every > 0:
        threading.Thread(target=pusher, daemon=True).start()
    buf = b""
    try:
        while True:
            data = conn.recv(4096)
            if not data:
                return
            buf += data
            while len(buf) >= 3:
                if buf[0] != 0x3C:
                    buf = buf[1:]
                    continue
                (n,) = struct.unpack_from("<H", buf, 1)
                if len(buf) < 3 + n:
                    break
                payload, buf = buf[3:3 + n], buf[3 + n:]
                for reply in radio._handle(payload):
                    send(reply)
    except OSError as e:  # reset or broken pipe: drop this client, keep the radio serving
        print(f"connection lost: {e!r}", flush=True)
    finally:
        alive[0] = False
        conn.close()


def main():
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("--port", type=int, default=5000)
    ap.add_argument("--device", default=os.path.join(HERE, "devices/meshcore-companion.json"))
    ap.add_argument("--contacts", type=int, help="generate a radio with this many contacts")
    ap.add_argument("--messages", type=int, default=0, help="queued messages when generating")
    ap.add_argument("--push-every", type=float, default=0, help="seconds between live messages")
    ap.add_argument("--seed", type=int, default=1)
    args = ap.parse_args()

    if args.contacts is not None:
        radio = MeshCoreRadio(generate(args.contacts, args.messages, args.seed))
    else:
        radio = MeshCoreRadio.load(args.device)
    srv = socket.socket()
    srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    srv.bind(("127.0.0.1", args.port))
    srv.listen(1)
    print(f"{radio.spec['name']}: {len(radio.spec['contacts'])} contacts, "
          f"{len(radio.inbox)} queued messages on 127.0.0.1:{args.port}", flush=True)
    rng = random.Random(args.seed + 1)
    while True:
        conn, _ = srv.accept()
        conn.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
        print(f"app connected; {len(radio.inbox)} queued", flush=True)
        serve_client(conn, radio, args.push_every, rng)
        print(f"app disconnected; {len(radio.received)} frames so far", flush=True)


if __name__ == "__main__":
    main()
