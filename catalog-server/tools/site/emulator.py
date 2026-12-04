#!/usr/bin/env python3
"""Drives the app on an Android emulator to take the site's screenshots and screen recordings.

    python3 catalog-server/tools/site/emulator.py <command> ...

  start [--clear]                 open the app (--clear wipes its data first: back to the welcome screen)
  demo on | off                   a tidy status bar: 21:30, full battery, full Wi-Fi, no notifications
  texts                           list the labels on screen (to find what to tap)
  tap <label> [nth]               tap a button by its text or content description ("=Launch" = exact match)
  wait <label> [secs]             wait until a label is on screen (default 20 s)
  swipe x1 y1 x2 y2 [ms]          drag a finger, in screen pixels (1080 x 2400 on the Pixel AVD)
  key <keycode>                   press a key, e.g. KEYCODE_BACK
  capture <name>                  screenshot -> captures/<name>.webp (beside this script), notification icon painted out
  record <name> <secs>            start a screen recording (720 x 1600) and return at once, so you can drive
  fetch <name>                    wait for that recording to end -> clips/<name>.mp4

adb must be on PATH. With more than one device attached, set ANDROID_SERIAL (adb reads it itself).
Taps and captures use `uiautomator dump`, so wait for a screen's label before capturing it, or you get a
picture of the transition. Needs Pillow and numpy for capture.
"""
import os
import re
import subprocess
import sys
import time

PKG = "co.immanuel.arkspacetrace"
ACTIVITY = f"{PKG}/ark.spacetrace.app.MainActivity"
TOOLS = os.path.dirname(os.path.abspath(__file__))
CAPTURES = os.path.join(TOOLS, "captures")
CLIPS = os.path.join(TOOLS, "clips")


def adb(*args, text=False):
    return subprocess.run(["adb", *args], capture_output=True, text=text)


def demo(cmd, *extra):
    adb("shell", "am", "broadcast", "-a", "com.android.systemui.demo", "-e", "command", cmd, *extra)


def dump():
    for _ in range(3):
        adb("shell", "uiautomator", "dump", "/sdcard/ui.xml")
        xml = adb("exec-out", "cat", "/sdcard/ui.xml", text=True).stdout
        if "<node" in xml:
            return xml
    return ""


def nodes():
    out = []
    for m in re.finditer(r"<node [^>]*>", dump()):
        n = m.group(0)
        t = re.search(r'text="([^"]*)"', n)
        d = re.search(r'content-desc="([^"]*)"', n)
        b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n)
        if b:
            out.append((t.group(1) if t else "", d.group(1) if d else "", tuple(map(int, b.groups()))))
    return out


def find(label, nth=0):
    exact = label.startswith("=")
    label = label.lstrip("=")
    found = nodes()
    hits = [h for h in found if label in (h[0], h[1])]
    if not hits and not exact:  # "Launch" alone would also match "Press Launch to find out"
        hits = [h for h in found if label in h[0] or label in h[1]]
    return hits[nth] if len(hits) > nth else None


def capture(name):
    import numpy as np
    from PIL import Image
    from io import BytesIO

    im = Image.open(BytesIO(adb("exec-out", "screencap", "-p").stdout)).convert("RGB")
    a = np.asarray(im).astype(int)
    if (a[14:48, 35:80].sum(axis=2) > 450).any():  # a status bar with a clock: cover the icon beside it
        im.paste(im.crop((190, 0, 228, 62)), (98, 0))
    os.makedirs(CAPTURES, exist_ok=True)
    path = os.path.join(CAPTURES, name + ".webp")
    im.save(path, quality=92, method=6)
    print("saved", os.path.relpath(path), im.size)


def main(argv):
    if not argv:
        sys.exit(__doc__)
    cmd, args = argv[0], argv[1:]
    if cmd == "start":
        if "--clear" in args:
            adb("shell", "pm", "clear", PKG)
        adb("shell", "input", "keyevent", "KEYCODE_WAKEUP")
        adb("shell", "am", "start", "-W", "-n", ACTIVITY)
    elif cmd == "demo" and args[:1] == ["on"]:
        adb("shell", "settings", "put", "global", "sysui_demo_allowed", "1")
        demo("enter")
        demo("clock", "-e", "hhmm", "2130")
        demo("battery", "-e", "level", "100", "-e", "plugged", "false")
        demo("network", "-e", "wifi", "show", "-e", "level", "4", "-e", "fully", "true")
        for kind in ("mobile", "airplane", "nosim"):
            demo("network", "-e", kind, "hide")
        demo("notifications", "-e", "visible", "false")
        demo("status", *sum((["-e", s, "hide"] for s in (
            "volume", "bluetooth", "location", "alarm", "vpn", "managed_profile", "sync", "zen", "mute",
            "cast", "hotspot", "eri", "tty", "speakerphone")), []))
    elif cmd == "demo" and args[:1] == ["off"]:
        demo("exit")
        adb("shell", "settings", "put", "global", "sysui_demo_allowed", "0")
    elif cmd == "texts":
        print([t or d for t, d, _ in nodes() if t or d])
    elif cmd == "tap":
        hit = find(args[0], int(args[1]) if len(args) > 1 else 0)
        if not hit:
            sys.exit(f"not found: {args[0]}")
        x1, y1, x2, y2 = hit[2]
        adb("shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))
        print("tapped", (hit[0] or hit[1])[:60])
    elif cmd == "wait":
        end = time.time() + (float(args[1]) if len(args) > 1 else 20)
        while time.time() < end:
            if find(args[0]):
                return
        sys.exit(f"timed out waiting for {args[0]}")
    elif cmd == "swipe":
        adb("shell", "input", "swipe", *args[:4], args[4] if len(args) > 4 else "400")
    elif cmd == "key":
        adb("shell", "input", "keyevent", args[0])
    elif cmd == "capture":
        capture(args[0])
    elif cmd == "record":
        subprocess.Popen(["adb", "shell", "screenrecord", "--size", "720x1600", "--bit-rate", "8000000",
                          "--time-limit", args[1], f"/sdcard/{args[0]}.mp4"],
                         stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        time.sleep(1)  # let the recorder start before the first move
    elif cmd == "fetch":
        adb("shell", "sleep 1; while pgrep screenrecord >/dev/null; do sleep 1; done")
        os.makedirs(CLIPS, exist_ok=True)
        path = os.path.join(CLIPS, args[0] + ".mp4")
        adb("pull", f"/sdcard/{args[0]}.mp4", path)
        print("saved", os.path.relpath(path))
    else:
        sys.exit(__doc__)


if __name__ == "__main__":
    main(sys.argv[1:])
