#!/usr/bin/env python3
"""Private, user-triggered diagnostics for the disposable Muse test device."""
import base64
import hmac
import html
import ipaddress
import json
import os
import secrets
import signal
import re
from pathlib import Path
import subprocess
import time
import urllib.parse
import urllib.request
from http.server import BaseHTTPRequestHandler, HTTPServer

import websocket

PACKAGE = "com.adit.managermuse"
ORIGINS = {"muse.ai", "www.muse.ai"}
BUTTON_LABELS = {
    "allow", "allow once", "always allow", "allow access", "approve",
    "approve once", "approve request", "approve always", "deny", "reject",
    "decline", "don't allow", "do not allow", "not now", "setuju", "setujui",
    "izinkan", "tolak", "jangan izinkan", "cancel", "continue"
}
SAFE_TAGS = {"div", "section", "article", "dialog", "main", "form", "aside"}
SAFE_ROLES = {"dialog", "alertdialog", "group", "region", "article", "form"}
# No chat text, IDs, URLs, form values, images, or credentials may leave this probe.
PROBE_JS = r"""(function () {
  if (location.origin !== 'https://muse.ai' &&
      location.origin !== 'https://www.muse.ai') return [];
  var allowed = new Set(__LABELS__);
  var selector = 'button,[role="button"],input[type="button"],input[type="submit"]';
  function label(el) {
    var value = (el.getAttribute('aria-label') || el.innerText || '')
      .replace(/\u2019/g, "'").replace(/\s+/g, ' ').trim().toLowerCase();
    return allowed.has(value) ? value : null;
  }
  function visible(el) {
    var box = el.getBoundingClientRect(), style = getComputedStyle(el);
    return box.width > 0 && box.height > 0 && style.visibility === 'visible' &&
      style.display !== 'none' && !el.disabled && !el.closest('[hidden],[inert],[aria-hidden="true"]');
  }
  var result = [], seen = new Set();
  var controls = Array.from(document.querySelectorAll(selector)).slice(-250);
  for (var button of controls) {
    if (!visible(button) || !label(button)) continue;
    var container = button.parentElement;
    for (var depth = 0; container && depth < 5; depth++, container = container.parentElement) {
      if (container === document.body || container === document.documentElement) break;
      var text = container.innerText || '';
      if (text.length > 1600) break;
      var related = Array.from(container.querySelectorAll(selector))
        .filter(visible).map(label).filter(Boolean);
      var distinct = Array.from(new Set(related)).sort();
      if (distinct.length < 2) continue;
      if (!seen.has(container)) {
        seen.add(container);
        result.push({
          depth: depth,
          tag: container.tagName.toLowerCase(),
          role: container.getAttribute('role') || '',
          hasTestId: container.hasAttribute('data-testid'),
          hasPermissionWords: /\b(permission|approval|authorization|persetujuan|izin)\b|allow access|approve this action/i.test(text),
          buttons: distinct
        });
      }
      break;
    }
    if (result.length >= 12) break;
  }
  return result;
})()""".replace("__LABELS__", json.dumps(sorted(BUTTON_LABELS)))


def adb(*args):
    return subprocess.run(
        ["adb", *args], capture_output=True, text=True, timeout=8
    ).stdout.strip()


def last_scan():
    try:
        value = json.loads(adb("shell", "run-as", PACKAGE, "cat", "files/approval-slot-1.json"))
        count = value.get("count")
        timestamp = value.get("scannedAt")
        if type(count) is int and 0 <= count <= 20 and type(timestamp) is int and timestamp > 0:
            return {"candidateCount": count, "ageSeconds": max(0, int(time.time() - timestamp / 1000))}
    except (ValueError, OSError, subprocess.TimeoutExpired):
        pass
    return None


def sanitize(value):
    if not isinstance(value, list):
        return []
    result = []
    for item in value[:12]:
        if not isinstance(item, dict):
            continue
        raw_buttons = item.get("buttons")
        if not isinstance(raw_buttons, list):
            continue
        labels = sorted({v for v in raw_buttons if isinstance(v, str) and v in BUTTON_LABELS})
        if len(labels) < 2:
            continue
        tag = item.get("tag")
        role = item.get("role")
        depth = item.get("depth")
        result.append({
            "tag": tag if isinstance(tag, str) and tag in SAFE_TAGS else "other",
            "role": role if isinstance(role, str) and role in SAFE_ROLES else "",
            "depth": depth if type(depth) is int and 0 <= depth < 5 else None,
            "hasTestId": item.get("hasTestId") is True,
            "hasPermissionWords": item.get("hasPermissionWords") is True,
            "buttons": labels,
        })
    return result


def mirror_pid():
    """Use only the supervisor-managed scrcpy process on this runner."""
    try:
        pid_file = Path(os.environ["MUSE_TEST_PRIVATE_DIR"]) / "scrcpy.pid"
        pid = int(pid_file.read_text().strip())
        if pid <= 1:
            return None
        command = Path(f"/proc/{pid}/cmdline").read_bytes().split(b"\0", 1)[0]
        if Path(os.fsdecode(command)).name != "scrcpy":
            return None
        return pid
    except (OSError, ValueError, KeyError):
        return None


def device_health():
    """Return coarse state only, without page content or raw Android logs."""
    report = {
        "adb": "unavailable",
        "mirror": "running" if mirror_pid() else "unavailable",
        "screen": "unknown",
        "managerProcess": False,
        "slot1Process": False,
        "foreground": "unknown",
        "latestAppCrash": None,
    }
    try:
        if adb("get-state") != "device":
            return report
        report["adb"] = "device"
        report["managerProcess"] = bool(adb("shell", "pidof", PACKAGE).split())
        report["slot1Process"] = bool(adb("shell", "pidof", PACKAGE + ":muse_slot_1").split())
        power = adb("shell", "dumpsys", "power")
        match = re.search(r"mWakefulness=(Awake|Asleep|Dozing|Dreaming)\b", power)
        if match:
            report["screen"] = match.group(1).lower()
        activity = adb("shell", "dumpsys", "activity", "activities")
        for line in activity.splitlines():
            if "topResumedActivity" not in line and "mResumedActivity" not in line:
                continue
            if PACKAGE + "/.MainActivity" in line:
                report["foreground"] = "manager"
            elif "MuseSlot1Activity" in line and PACKAGE in line:
                report["foreground"] = "muse1"
            elif PACKAGE in line:
                report["foreground"] = "other-manager-activity"
            else:
                report["foreground"] = "other"
            break

        # Crash messages can contain credentials or conversation context.
        # Export only the known process type and exception class.
        logs = adb("logcat", "-b", "crash", "-d", "-t", "150")
        lines = logs.splitlines()
        for index, line in enumerate(lines):
            if "Process: " + PACKAGE not in line:
                continue
            suffix = line.split("Process: " + PACKAGE, 1)[1].split(",", 1)[0].strip()
            process = "main" if not suffix else "muse-slot" if re.fullmatch(r":muse_slot_[1-5]", suffix) else "other"
            error_class = None
            for following in lines[index + 1:index + 5]:
                match = re.search(r"AndroidRuntime:\s+((?:java|android|kotlin|androidx)\.[A-Za-z0-9_.$]+(?:Exception|Error))\b", following)
                if match:
                    error_class = match.group(1)
                    break
            report["latestAppCrash"] = {"process": process, "exception": error_class}
    except (OSError, subprocess.TimeoutExpired):
        pass
    return report


def recover_display():
    """Wake the test device and request a fresh mirror, preserving app storage."""
    previous = mirror_pid()
    try:
        if adb("get-state") != "device":
            return {"result": "android-unavailable", "health": device_health()}
        adb("shell", "input", "keyevent", "KEYCODE_WAKEUP")
        if previous is not None and mirror_pid() == previous:
            os.kill(previous, signal.SIGTERM)
        deadline = time.monotonic() + 12
        while time.monotonic() < deadline:
            current = mirror_pid()
            if current is not None and current != previous:
                return {"result": "mirror-restarted", "health": device_health()}
            time.sleep(0.5)
        return {"result": "mirror-restart-pending", "health": device_health()}
    except (OSError, subprocess.TimeoutExpired):
        return {"result": "recovery-unavailable", "health": device_health()}


def reopen_manager():
    try:
        if adb("get-state") != "device":
            return {"result": "android-unavailable", "health": device_health()}
        adb("shell", "input", "keyevent", "KEYCODE_WAKEUP")
        adb("shell", "am", "start", "-W", "--activity-clear-top", "-n", PACKAGE + "/.MainActivity")
        return {"result": "manager-open-requested", "health": device_health()}
    except (OSError, subprocess.TimeoutExpired):
        return {"result": "manager-open-unavailable", "health": device_health()}


def inspect():
    report = {"lastScan": last_scan(), "webView": "unavailable", "controlGroups": [], "health": device_health()}
    port = None
    try:
        pid = adb("shell", "pidof", PACKAGE + ":muse_slot_1").split()
        if len(pid) != 1 or not pid[0].isdigit():
            report["webView"] = "open-slot-1"
            return report
        number = adb("forward", "tcp:0", f"localabstract:webview_devtools_remote_{pid[0]}")
        if not number.isdigit():
            return report
        port = int(number)
        with urllib.request.urlopen(f"http://127.0.0.1:{port}/json/list", timeout=4) as response:
            pages = json.load(response)
        for page in pages:
            location = urllib.parse.urlsplit(page.get("url", ""))
            target = urllib.parse.urlsplit(page.get("webSocketDebuggerUrl", ""))
            if location.scheme != "https" or location.hostname not in ORIGINS:
                continue
            if target.scheme != "ws" or target.hostname not in ("127.0.0.1", "localhost") or target.port != port:
                continue
            connection = websocket.create_connection(target.geturl(), timeout=5, suppress_origin=True)
            try:
                connection.send(json.dumps({"id": 1, "method": "Runtime.evaluate",
                    "params": {"expression": PROBE_JS, "returnByValue": True}}))
                answer = None
                for _ in range(10):
                    message = json.loads(connection.recv())
                    if message.get("id") == 1:
                        answer = message
                        break
                if answer is not None:
                    value = answer.get("result", {}).get("result", {}).get("value")
                    if isinstance(value, list):
                        report["controlGroups"] = sanitize(value)
                        report["webView"] = "inspected"
                        break
            finally:
                connection.close()
        return report
    except Exception:
        # DevTools responses and exception messages may contain private data.
        return report
    finally:
        if port is not None:
            try:
                adb("forward", "--remove", f"tcp:{port}")
            except (OSError, subprocess.TimeoutExpired):
                pass


def serve():
    address = str(ipaddress.IPv4Address(os.environ["MUSE_TEST_ADDRESS"]))
    peers = {str(ipaddress.IPv4Address(os.environ["MUSE_TEST_PEER"]))}
    tablet = os.environ.get("MUSE_TEST_TABLET", "")
    if tablet:
        peers.add(str(ipaddress.IPv4Address(tablet)))
    password = os.environ["MUSE_TEST_PASSWORD"]
    deadline = time.monotonic() + int(os.environ["MUSE_TEST_MINUTES"]) * 60
    auth = "Basic " + base64.b64encode(("muse:" + password).encode()).decode("ascii")
    nonce = secrets.token_urlsafe(24)
    state = {"ended": False, "result": None}

    class Handler(BaseHTTPRequestHandler):
        def setup(self):
            super().setup()
            self.connection.settimeout(10)

        def log_message(self, *_):
            pass

        def authorized(self):
            if self.client_address[0] not in peers:
                self.send_error(403)
                return False
            provided = self.headers.get("Authorization", "")
            if not hmac.compare_digest(provided.encode(), auth.encode()):
                self.send_response(401)
                self.send_header("WWW-Authenticate", 'Basic realm="Manager Muse Test"')
                self.send_header("Cache-Control", "no-store")
                self.end_headers()
                return False
            return True

        def page(self):
            result = html.escape(json.dumps(state["result"], indent=2)) if state["result"] else "Belum diperiksa."
            body = f"""<!doctype html><html lang="id"><meta name="viewport" content="width=device-width,initial-scale=1">
            <title>Manager Muse Test</title><style>body{{font:16px system-ui;margin:24px;background:#f4f8f6;color:#123b2d}}button,a{{display:block;padding:12px;margin:12px 0}}pre{{white-space:pre-wrap;overflow-wrap:anywhere}}</style>
            <h1>Manager Muse Test</h1><p>Buka emulator, login sendiri di Muse 1, dan tampilkan kartu izin.
            Kembali ke halaman ini saat kartu masih terbuka.</p>
            <a href="http://{address}:6080/vnc.html?autoconnect=true&resize=scale" target="_blank" rel="noopener">Buka layar emulator</a>
            <form method="post" action="/inspect"><input type="hidden" name="nonce" value="{nonce}"><button>Periksa kartu sekarang</button></form>
            <form method="post" action="/health"><input type="hidden" name="nonce" value="{nonce}"><button>Periksa status emulator</button></form>
            <form method="post" action="/recover"><input type="hidden" name="nonce" value="{nonce}"><button>Pulihkan layar</button></form>
            <form method="post" action="/reopen"><input type="hidden" name="nonce" value="{nonce}"><button>Buka ulang Manager Muse</button></form>
            <pre>{result}</pre><p>Hasil hanya berisi status perangkat, bentuk kontrol, dan label umum.</p>
            <form method="post" action="/finish"><input type="hidden" name="nonce" value="{nonce}"><button>Akhiri sesi emulator</button></form></html>"""
            self.send_response(200)
            self.send_header("Content-Type", "text/html; charset=utf-8")
            self.send_header("Cache-Control", "no-store")
            self.send_header("X-Frame-Options", "DENY")
            self.end_headers()
            self.wfile.write(body.encode())

        def do_GET(self):
            if self.authorized():
                self.page()

        def do_POST(self):
            if not self.authorized():
                return
            try:
                length = int(self.headers.get("Content-Length", "0"))
            except ValueError:
                self.send_error(400)
                return
            if not 0 < length < 256:
                self.send_error(400)
                return
            fields = urllib.parse.parse_qs(self.rfile.read(length).decode())
            if not hmac.compare_digest(fields.get("nonce", [""])[0], nonce):
                self.send_error(403)
                return
            if self.path == "/inspect":
                state["result"] = inspect()
                print("APPROVAL_PROBE " + json.dumps(state["result"]), flush=True)
            elif self.path == "/health":
                state["result"] = device_health()
                print("EMULATOR_HEALTH " + json.dumps(state["result"]), flush=True)
            elif self.path == "/recover":
                state["result"] = recover_display()
                print("EMULATOR_RECOVERY " + json.dumps(state["result"]), flush=True)
            elif self.path == "/reopen":
                state["result"] = reopen_manager()
                print("EMULATOR_REOPEN " + json.dumps(state["result"]), flush=True)
            elif self.path == "/finish":
                state["ended"] = True
            else:
                self.send_error(404)
                return
            self.page()

    with HTTPServer((address, 6081), Handler) as server:
        server.timeout = 1
        print("Private test ready. Open the diagnostic page via Tailscale:", flush=True)
        print(f"http://{address}:6081/", flush=True)
        while not state["ended"] and time.monotonic() < deadline:
            server.handle_request()
    print("Interactive test session ended.", flush=True)


if __name__ == "__main__":
    serve()
