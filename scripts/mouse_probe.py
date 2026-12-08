#!/usr/bin/env python3
"""Feed identical, scripted mouse motion to a running Relic Rider window and read what it received.

Creates a virtual mouse+keyboard through /dev/uinput (writable by the desktop user via an ACL on
this machine), so the motion goes through the kernel, libinput and the compositor exactly like a
real mouse. For each mouse mode the game offers (F8 switches raw <-> accelerated), it presses R,
does a slow and a fast swipe of known counts, presses R again and reads the game's
"mouse readout x=... mode=..." line from a log: the desktop game's stdout, or the web build's local
server log (the web build GETs __probe?<line> on R/F8, only when served from localhost).

    python3 scripts/mouse_probe.py --title '^Relic Rider \\(prototype\\)' --log <desktop game log>
    python3 scripts/mouse_probe.py --title '^Relic Rider' --class chromium --web --log <server log>

It takes over the pointer and keyboard focus for ~15 s, and presses Escape at the end.
"""
import argparse
import fcntl
import json
import os
import re
import struct
import subprocess
import sys
import time
import urllib.parse

EV_SYN, EV_KEY, EV_REL = 0, 1, 2
SYN_REPORT, REL_X, REL_Y = 0, 0, 1
BTN_LEFT, BTN_RIGHT, KEY_ESC, KEY_R, KEY_F8 = 0x110, 0x111, 1, 19, 66
UI_SET_EVBIT, UI_SET_KEYBIT, UI_SET_RELBIT = 0x40045564, 0x40045565, 0x40045566
UI_DEV_SETUP, UI_DEV_CREATE, UI_DEV_DESTROY = 0x405C5503, 0x5501, 0x5502

# (name, events, counts per event, seconds between events): 2, 5 and 20 counts/ms at ~1000 Hz
SWIPES = [("slow", 300, 2, 0.001), ("medium", 300, 5, 0.001), ("fast", 300, 20, 0.001)]


class VirtualMouse:
    def __init__(self):
        self.fd = os.open("/dev/uinput", os.O_WRONLY | os.O_NONBLOCK)
        for ev in (EV_KEY, EV_REL, EV_SYN):
            fcntl.ioctl(self.fd, UI_SET_EVBIT, ev)
        for key in (BTN_LEFT, BTN_RIGHT, KEY_ESC, KEY_R, KEY_F8):
            fcntl.ioctl(self.fd, UI_SET_KEYBIT, key)
        for rel in (REL_X, REL_Y):
            fcntl.ioctl(self.fd, UI_SET_RELBIT, rel)
        setup = struct.pack("HHHH80sI", 0x03, 0x1234, 0x5678, 1, b"relicrider-probe-mouse", 0)
        fcntl.ioctl(self.fd, UI_DEV_SETUP, setup)
        fcntl.ioctl(self.fd, UI_DEV_CREATE)
        time.sleep(1.0)  # let libinput and the compositor pick the device up

    def _emit(self, typ, code, value):
        os.write(self.fd, struct.pack("llHHi", 0, 0, typ, code, value))

    def _syn(self):
        self._emit(EV_SYN, SYN_REPORT, 0)

    def move_x(self, dx):
        self._emit(EV_REL, REL_X, dx)
        self._syn()

    def tap(self, code):
        self._emit(EV_KEY, code, 1)
        self._syn()
        time.sleep(0.06)
        self._emit(EV_KEY, code, 0)
        self._syn()
        time.sleep(0.1)

    def close(self):
        fcntl.ioctl(self.fd, UI_DEV_DESTROY)
        os.close(self.fd)


def find_window(title_re, cls):
    clients = json.loads(subprocess.check_output(["hyprctl", "clients", "-j"]))
    for c in clients:
        if re.search(title_re, c["title"]) and (cls is None or cls in c["class"]):
            return c
    sys.exit(f"no window with title /{title_re}/" + (f" and class {cls}" if cls else ""))


def readouts(log):
    """Every 'mouse readout' line in the log so far (URL-decoded for the web server log)."""
    with open(log, errors="replace") as f:
        text = f.read()
    lines = []
    for raw in text.splitlines():
        line = urllib.parse.unquote(raw)
        m = re.search(r"mouse readout (x=\S+ y=\S+ mode=.*?)(?: HTTP/|$)", line)
        if m:
            lines.append(m.group(1).strip())
    return lines


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--title", required=True, help="regex for the game window title")
    ap.add_argument("--class", dest="cls", help="substring of the window class (e.g. chromium)")
    ap.add_argument("--log", required=True, help="file the game's readout lines land in")
    ap.add_argument("--web", action="store_true", help="re-click after F8 (browsers lock on click)")
    ap.add_argument("--passes", type=int, default=2, help="1 = current mode only (no F8)")
    args = ap.parse_args()

    win = find_window(args.title, args.cls)
    # Hyprland 0.57+ dispatches are Lua (hl.dsp.*); the old "focuswindow address:..." form fails.
    subprocess.run(["hyprctl", "dispatch", f'hl.dsp.focus({{ window = "address:{win["address"]}" }})'],
                   check=True, stdout=subprocess.DEVNULL)
    x, y = win["at"]
    w, h = win["size"]
    subprocess.run(["hyprctl", "dispatch", f"hl.dsp.cursor.move({{ x = {x + w // 2}, y = {y + h // 2} }})"],
                   check=True, stdout=subprocess.DEVNULL)
    time.sleep(0.3)

    dev = VirtualMouse()
    results = []
    try:
        dev.tap(BTN_LEFT)  # grab the mouse
        time.sleep(0.6)
        for mode_pass in range(args.passes):
            dev.tap(KEY_R)  # zero the readout
            time.sleep(0.4)
            for name, events, per, gap in SWIPES:
                for _ in range(events):
                    dev.move_x(per)
                    time.sleep(gap)
                time.sleep(0.4)
                before = len(readouts(args.log))
                dev.tap(KEY_R)
                time.sleep(0.6)
                lines = readouts(args.log)
                got = lines[before] if len(lines) > before else "(no readout logged)"
                results.append((name, events * per, got))
            if mode_pass < args.passes - 1:
                dev.tap(KEY_F8)  # switch raw <-> accelerated
                time.sleep(0.4)
                if args.web:
                    dev.tap(BTN_LEFT)  # browsers only re-lock on a click
                    time.sleep(0.8)
        dev.tap(KEY_ESC)
    finally:
        dev.close()

    for name, sent, got in results:
        print(f"{name:6s} sent {sent:5d} counts -> {got}")


if __name__ == "__main__":
    main()
