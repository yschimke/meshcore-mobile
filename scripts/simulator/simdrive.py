"""Minimal programmatic driver for `compose-preview android-simulator --control stdio`.

    with Simulator(["app.apk"], extra=["--launcher"]) as sim:
        sim.cmd("tap", text="Settings")
        sim.screenshot("out/settings.png")
        ev = sim.wait_event(lambda e: e.get("event") == "notification", timeout=10)

Events arrive on a background thread; `on_event` handlers run there too, so a handler may call
`sim.cmd(...)` (e.g. a BLE peripheral answering a GATT write).
"""
import json
import os
import queue
import subprocess
import sys
import threading
import time


class SimError(RuntimeError):
    pass


class Simulator:
    def __init__(self, apks, extra=(), log_path=None, cli=None, env=None, verbose=False):
        # SIM_CLI: the android-simulator binary (default: `compose-preview android-simulator`).
        cli = cli or (os.environ.get("SIM_CLI", "").split() or ["compose-preview", "android-simulator"])
        args = [*cli, *apks, "--control", "stdio", "--headless", *extra]
        self.verbose = verbose
        self._log = open(log_path, "w") if log_path else subprocess.DEVNULL
        self.proc = subprocess.Popen(
            args, stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=self._log,
            text=True, bufsize=1, env={**os.environ, **(env or {})})
        self._next = 0
        self._lock = threading.Lock()
        self._pending = {}
        self.events = []  # every event, in order
        self._cond = threading.Condition()
        self._handlers = []
        self.ready = None
        threading.Thread(target=self._read, daemon=True).start()

    # -- plumbing ---------------------------------------------------------------------------
    def _read(self):
        for line in self.proc.stdout:
            line = line.strip()
            if not line.startswith("{"):
                continue
            try:
                msg = json.loads(line)
            except ValueError:
                continue
            if self.verbose:
                print("<-", line[:300], file=sys.stderr)
            if "event" in msg:
                with self._cond:
                    self.events.append(msg)
                    if msg["event"] == "ready":
                        self.ready = msg
                    self._cond.notify_all()
                for h in list(self._handlers):
                    try:
                        h(msg)
                    except Exception as e:  # keep the reader alive
                        print(f"handler error: {e!r}", file=sys.stderr)
            elif "id" in msg:
                q = self._pending.pop(msg["id"], None)
                if q:
                    q.put(msg)
        with self._cond:
            self._cond.notify_all()

    def on_event(self, handler):
        self._handlers.append(handler)
        return handler

    def wait_ready(self, timeout=300, devices=1):
        deadline = time.time() + timeout
        with self._cond:
            while sum(1 for e in self.events if e["event"] == "ready") < devices:
                if self.proc.poll() is not None:
                    raise SimError(f"simulator exited with {self.proc.returncode}")
                left = deadline - time.time()
                if left <= 0:
                    raise SimError("timed out waiting for ready")
                self._cond.wait(min(left, 1))
        return self.ready

    def cmd(self, _cmd, timeout=120, check=True, **kw):
        name = _cmd
        with self._lock:
            self._next += 1
            cid = self._next
        msg = {"id": cid, "cmd": name, **kw}
        q = queue.Queue()
        self._pending[cid] = q
        line = json.dumps(msg)
        if self.verbose:
            print("->", line[:300], file=sys.stderr)
        with self._lock:
            self.proc.stdin.write(line + "\n")
            self.proc.stdin.flush()
        try:
            reply = q.get(timeout=timeout)
        except queue.Empty:
            raise SimError(f"{name}: no reply in {timeout}s")
        if check and not reply.get("ok"):
            raise SimError(f"{name} {kw}: {reply.get('error')}")
        return reply.get("result", reply)

    def wait_event(self, pred, timeout=30, since=0):
        """First event (index >= since) matching pred; raises on timeout."""
        deadline = time.time() + timeout
        with self._cond:
            while True:
                for e in self.events[since:]:
                    if pred(e):
                        return e
                left = deadline - time.time()
                if left <= 0:
                    raise SimError("timed out waiting for event")
                self._cond.wait(min(left, 1))

    def mark(self):
        """Index to pass as `since` to only see events after now."""
        with self._cond:
            return len(self.events)

    # -- conveniences -----------------------------------------------------------------------
    def screenshot(self, path, **kw):
        os.makedirs(os.path.dirname(os.path.abspath(path)), exist_ok=True)
        return self.cmd("screenshot", path=os.path.abspath(path), **kw)

    def texts(self, **kw):
        """Every visible text/desc in the hierarchy (flat)."""
        h = self.cmd("hierarchy", flat=True, **kw)
        out = []

        def walk(n):
            if isinstance(n, dict):
                for k in ("text", "desc"):
                    if n.get(k):
                        out.append(n[k])
                for v in n.values():
                    walk(v)
            elif isinstance(n, list):
                for v in n:
                    walk(v)
        walk(h)
        return out

    def wait_text(self, text, timeout=20, **kw):
        deadline = time.time() + timeout
        while True:
            found = self.cmd("find", text=text, check=False, **kw)
            nodes = found.get("nodes") if isinstance(found, dict) else None
            if nodes:
                return nodes
            if time.time() > deadline:
                raise SimError(f"text {text!r} not shown; have {self.texts(**kw)[:40]}")
            self.cmd("wait", ms=500, **kw)

    def close(self):
        try:
            if self.proc.poll() is None:
                self.cmd("quit", timeout=10, check=False)
        except Exception:
            pass
        try:
            self.proc.wait(timeout=20)
        except subprocess.TimeoutExpired:
            self.proc.kill()

    def __enter__(self):
        self.wait_ready()
        return self

    def __exit__(self, *exc):
        self.close()
