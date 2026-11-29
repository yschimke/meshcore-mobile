#!/usr/bin/env python3
"""MeshCore: pair a new (fake) companion radio over simulated BLE, sync, chat, reconnect.

  pair_companion_test.py <app.apk> [--device devices/meshcore-companion.json] [--pair wear.apk]
"""
import argparse
import json
import os
import sys
import time

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from simdrive import Simulator, SimError  # noqa: E402
from meshcore_radio import MeshCoreRadio  # noqa: E402

HERE = os.path.dirname(os.path.abspath(__file__))
ap = argparse.ArgumentParser()
ap.add_argument("apk")
ap.add_argument("--device", default=os.path.join(HERE, "devices/meshcore-companion.json"))
ap.add_argument("--pair")
ap.add_argument("--out", default=os.path.join(HERE, "../../build/simulator/pair-companion"))
ap.add_argument("-v", action="store_true")
args = ap.parse_args()
os.makedirs(args.out, exist_ok=True)

results = []


findings = []


def note(name, detail=""):
    """A behaviour worth knowing that is not (yet) a requirement."""
    findings.append({"finding": name, "detail": str(detail)[:400]})
    print("NOTE " + name + (f" — {detail}" if detail else ""))


def check(name, cond, detail=""):
    results.append({"check": name, "ok": bool(cond), "detail": str(detail)[:400]})
    print(("PASS " if cond else "FAIL ") + name + (f" — {detail}" if detail and not cond else ""))


extra = ["--launcher"]
if args.pair:
    extra += ["--pair", args.pair, "--fingerprint", "google/sim/sim:15/AP/1:user/release-keys"]
sim = Simulator([args.apk], extra=extra, log_path=f"{args.out}/sim.log", verbose=args.v)
radio = MeshCoreRadio.load(args.device)
n = 0


def shot(label):
    global n
    n += 1
    sim.screenshot(f"{args.out}/{n:02d}-{label}.png")


try:
    sim.wait_ready(timeout=900, devices=2 if args.pair else 1)
    sim.cmd("permissions", policy="grant")
    sim.cmd("wait", until="still", ms=5000)
    shot("first-launch")
    check("first launch shows the scanner", "BLE" in sim.texts(), sim.texts()[:20])
    check("bluetooth adapter on by default", sim.cmd("bluetooth", op="status").get("enabled"))

    # 1. The radio comes into range; the app's scan finds it.
    radio.attach(sim)
    sim.cmd("tap", text="BLE")
    sim.cmd("wait", until="still", ms=3000)
    if sim.cmd("find", text="Grant permission").get("nodes"):
        shot("permission-gate")
        mark = sim.mark()
        sim.cmd("tap", text="Grant permission")
        ev = sim.wait_event(lambda e: e["event"] == "permissions" and e.get("state") == "answered",
                            since=mark, timeout=20)
        check("BLE permission request answered", ev.get("granted"), ev)
        print("permissions requested:", ev.get("granted"), "denied:", ev.get("denied"))
        sim.cmd("wait", until="still", ms=3000)
    try:
        sim.wait_text(radio.spec["name"], timeout=30)
        check("scan lists the advertised radio", True)
    except SimError as e:
        check("scan lists the advertised radio", False, e)
    shot("scan")
    scans = [e for e in sim.events if e["event"] == "bleScan"]
    check("app started a BLE scan", scans, scans[:1])

    # 2. Pick it: GATT connect, MTU, CCCD, AppStart handshake answered by the fake radio.
    sim.cmd("tap", text="Connect")
    try:
        sim.wait_text(radio.self_info["name"], timeout=40)
        check("handshake reached the device screen (SelfInfo name shown)", True)
    except SimError as e:
        check("handshake reached the device screen (SelfInfo name shown)", False, e)
    sim.cmd("wait", until="still", ms=4000)
    shot("connected")
    deadline = time.time() + 20
    while time.time() < deadline and not {"GetContacts", "GetChannel"} <= {x for x, _ in radio.received}:
        time.sleep(0.5)
    got = [name for name, _ in radio.received]
    for want in ("AppStart", "DeviceQuery", "GetBatteryAndStorage", "GetContacts", "GetChannel"):
        check(f"app sent {want}", want in got, got)
    gatt_ops = sorted({e.get("op") for e in sim.events if e["event"] == "gatt"})
    print("gatt ops:", gatt_ops)
    with open(f"{args.out}/after-connect-texts.json", "w") as f:
        json.dump(sim.texts(), f, indent=1)

    # 3. Contacts / channels from the radio's config are shown.
    texts = " | ".join(sim.texts())
    print("texts:", texts[:1500])
    for label in ("Contacts", "Channels", "Messages", "Chats"):
        if sim.cmd("find", text=label).get("nodes"):
            sim.cmd("tap", text=label)
            sim.cmd("wait", until="still", ms=2500)
            shot(label.lower())
            print(label, "->", sim.texts()[:30])
    all_texts = set()
    for e in [sim.texts()]:
        all_texts.update(e)

    # 4. An incoming message pushed by the radio: MessagesWaiting -> SyncNextMessage -> UI/notif.
    mark = sim.mark()
    radio.push_message({"type": "direct", "from": "Alice", "text": "Ping from the test"})
    time.sleep(3)
    sim.cmd("wait", until="still", ms=3000)
    check("app drained the queue after MessagesWaiting",
          [x for x, _ in radio.received].count("SyncNextMessage") >= 2,
          [x for x, _ in radio.received])
    notes = [e for e in sim.events[mark:] if e["event"] == "notification"]
    print("notification events after push:", json.dumps(notes)[:800])
    shot("after-push")

    # 4b. Reply to Alice: the app's SendTextMessage frame carries the typed text; the radio
    # answers Sent then SendConfirmed (delivery ack).
    try:
        sim.cmd("tap", text="Ping from the test")
        sim.cmd("wait", until="still", ms=3000)
        shot("chat-alice")
        sim.cmd("tap", text="Message")
        sim.cmd("text", text="Pong from the simulator")
        sim.cmd("tap", desc="Send")
        time.sleep(2)
        sim.cmd("wait", until="still", ms=3000)
        shot("chat-sent")
        sent = [h for x, h in radio.received if x == "SendTextMessage"]
        check("typed DM reached the radio",
              any(bytes.fromhex(h).find(b"Pong from the simulator") > 0 for h in sent), sent)
        check("sent message shown in chat", any("Pong from the simulator" in t for t in sim.texts()),
              sim.texts()[:20])
        sim.cmd("back")
        sim.cmd("wait", until="still", ms=2000)
    except SimError as e:
        check("reply to Alice", False, e)

    # 4c. A message while the app is in the background: does the user hear about it?
    sim.cmd("home")
    mark = sim.mark()
    radio.push_message({"type": "channel", "channel": 1, "text": "Background channel post"})
    time.sleep(3)
    sim.cmd("wait", ms=3000)
    notes = sim.cmd("notifications")
    print("notifications while backgrounded:", json.dumps(notes)[:800])
    if not any("Background channel post" in json.dumps(n) for n in notes.get("notifications", [])):
        note("a message received in the background posts no notification",
             "only: " + ", ".join(n.get("title") or "" for n in notes.get("notifications", [])))
    shot("home-after-background-message")
    sim.cmd("launch")
    sim.cmd("wait", until="still", ms=3000)

    # 5. Range loss and return.
    sim.cmd("bluetooth", op="disconnect", address=radio.address)
    sim.cmd("wait", until="still", ms=4000)
    shot("disconnected")
    print("after disconnect:", sim.texts()[:25])

    # 6. Process death: is the radio remembered as a saved device?
    sim.cmd("bluetooth", op="remove", address=radio.address)  # out of range: no scan result
    sim.cmd("kill")
    sim.cmd("launch")
    sim.cmd("wait", until="still", ms=5000)
    if sim.cmd("find", text="Saved").get("nodes"):
        sim.cmd("tap", text="Saved")
        sim.cmd("wait", until="still", ms=2500)
    shot("relaunch-saved")
    check("radio remembered after process death (Saved tab)",
          any(radio.spec["name"] in t or radio.self_info["name"] in t for t in sim.texts()),
          sim.texts()[:20])

    if args.pair:
        dl = sim.cmd("dataLayer")
        print("dataLayer:", json.dumps(dl)[:1500])
        sim.screenshot(f"{args.out}/watch.png", device="watch")
finally:
    with open(f"{args.out}/report.json", "w") as f:
        json.dump({"checks": results, "findings": findings, "framesFromApp": radio.received,
                   "events": [e for e in sim.events if e["event"] != "log"][-300:]}, f, indent=1)
    sim.close()
    print(f"{sum(r['ok'] for r in results)}/{len(results)} checks passed")
    sys.exit(0 if results and all(r["ok"] for r in results) else 1)
