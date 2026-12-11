#!/usr/bin/env python3
"""Exercise the installed Manager Muse debug APK on a disposable emulator."""

import os
import re
import subprocess
import time
import xml.etree.ElementTree as ET
from pathlib import Path

PACKAGE = "com.adit.managermuse"
OUT = Path(os.environ.get("SMOKE_OUTPUT", "smoke-results"))
OUT.mkdir(parents=True, exist_ok=True)


def adb(*args, timeout=35, check=True):
    result = subprocess.run(
        ["adb", *args], capture_output=True, text=True, timeout=timeout
    )
    if check and result.returncode:
        raise RuntimeError(f"adb {args[0]} failed: {result.stderr.strip()}")
    return result.stdout


def wait_until(condition, description, seconds=40):
    deadline = time.monotonic() + seconds
    while time.monotonic() < deadline:
        if condition():
            print(f"PASS: {description}", flush=True)
            return
        time.sleep(2)
    raise RuntimeError(f"Timed out: {description}")


def hierarchy():
    adb("shell", "uiautomator", "dump", "/sdcard/manager-muse-smoke.xml", timeout=25)
    return ET.fromstring(adb("exec-out", "cat", "/sdcard/manager-muse-smoke.xml"))


def find_label(root, label):
    for element in root.iter("node"):
        text = " ".join(element.get("text", "").split())
        if text == label:
            return element
    return None


def tap_label(label, attempts=5):
    for _ in range(attempts):
        try:
            element = find_label(hierarchy(), label)
            if element is not None:
                coordinates = [int(value) for value in re.findall(r"\d+", element.get("bounds", ""))]
                if len(coordinates) == 4:
                    left, top, right, bottom = coordinates
                    if right > left and bottom > top:
                        adb("shell", "input", "tap", str((left + right) // 2), str((top + bottom) // 2))
                        return
        except (RuntimeError, subprocess.TimeoutExpired, ET.ParseError):
            pass
        adb("shell", "input", "swipe", "540", "1550", "540", "650", "350")
        time.sleep(1)
    raise RuntimeError(f"Could not find visible UI label: {label}")


def resumed(activity):
    activities = adb("shell", "dumpsys", "activity", "activities")
    return any(
        activity in line and ("topResumedActivity" in line or "mResumedActivity" in line)
        for line in activities.splitlines()
    )


def open_main():
    adb("shell", "am", "start", "-W", "--activity-clear-top", "-n", PACKAGE + "/.MainActivity")
    wait_until(lambda: resumed("MainActivity"), "main Activity resumed")
    time.sleep(1)


def screenshot(name):
    with (OUT / name).open("wb") as image:
        subprocess.run(["adb", "exec-out", "screencap", "-p"], stdout=image, check=True, timeout=20)


def test_slot(slot):
    open_main()
    tap_label(f"{slot:02d} Muse {slot}")
    wait_until(lambda: resumed(f"MuseSlot{slot}Activity"), f"native Muse {slot} Activity")
    process_name = PACKAGE + f":muse_slot_{slot}"
    wait_until(lambda: bool(adb("shell", "pidof", process_name, check=False).strip()),
               f"separate process {slot}")
    storage = f"app_webview_muse_slot_{slot}"
    wait_until(lambda: storage in adb("shell", "run-as", PACKAGE, "ls", "-d", storage, check=False),
               f"separate WebView storage {slot}")
    wait_until(lambda: f"Slot {slot} native viewport" in adb("logcat", "-d", "-s", "ManagerMuseNative"),
               f"non-zero WebView layout {slot}")
    if slot == 1:
        time.sleep(8)
        screenshot("muse-login-or-network-state.png")
        try:
            xml = hierarchy()
            labels = " ".join(node.get("text", "") + " " + node.get("content-desc", "")
                              for node in xml.iter("node")).lower()
            if ("mobile number or email" in labels or "log in or create an account" in labels):
                print("PUBLIC LOGIN: Muse login controls visible", flush=True)
            else:
                print("PUBLIC LOGIN: not established by accessibility; screenshot saved", flush=True)
        except (RuntimeError, subprocess.TimeoutExpired, ET.ParseError):
            print("PUBLIC LOGIN: accessibility snapshot unavailable; screenshot saved", flush=True)


def main():
    adb("shell", "wm", "size", "1080x1920")
    adb("shell", "wm", "density", "420")
    adb("shell", "input", "keyevent", "KEYCODE_WAKEUP")
    adb("shell", "input", "keyevent", "82")
    for setting in ("window_animation_scale", "transition_animation_scale", "animator_duration_scale"):
        adb("shell", "settings", "put", "global", setting, "0")
    adb("logcat", "-c")
    open_main()
    screenshot("manager-home.png")

    for slot in range(1, 4):
        test_slot(slot)

    open_main()
    tap_label("Approval")
    time.sleep(2)
    root = hierarchy()
    if find_label(root, "Segarkan") is None or find_label(root, "Muse 1") is None:
        raise RuntimeError("Approval screen did not show its slot list")
    print("PASS: Approval screen opens with slot list", flush=True)
    screenshot("approval-screen.png")


if __name__ == "__main__":
    try:
        main()
    finally:
        (OUT / "native-logcat.txt").write_text(
            adb("logcat", "-d", "-s", "ManagerMuseNative", "AndroidRuntime", check=False)
        )
