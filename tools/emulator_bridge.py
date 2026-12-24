#!/usr/bin/env python3
"""Lends the emulator this computer's Bluetooth: passes lines between the debug app and a real device (KIND: atom or t-embed).

Usage: emulator_bridge.py [STATE]   STATE is a LinkState such as PRESS_BUTTON: only shows the screen for it, without a device.

The device may be plugged into this computer. While it is a keyboard and mouse, its input is caught here and printed,
nothing reaches the desktop. If that is not possible, nothing is sent.
"""
import json, os, select, socket, subprocess, sys, time
from esplink import KIND, Device, Input, usb_role

ADB = [os.path.expanduser(os.environ.get("ANDROID_SDK_ROOT", "~/Android/Sdk")) + "/platform-tools/adb", "-s", f"emulator-{os.environ.get('PORT', '5580')}"]
port = subprocess.run([*ADB, "forward", "tcp:0", f"localabstract:esputils-bridge-{KIND}"], check=True, capture_output=True, text=True).stdout.strip()
app = socket.create_connection(("127.0.0.1", int(port)))
def tell(line): app.sendall(line.encode() + b"\n")

if len(sys.argv) > 1:
    tell("#" + sys.argv[1])
    app.recv(1)  # Until the app or the user ends it.
    sys.exit()

d, buffer = Device(), b""
if d.known() and d.prop("Connected"): d.disconnect()
while True:
    if d.scan() is None or not d.connect():
        time.sleep(0.5)
        continue
    caught = None
    if usb_role() == "input":
        caught = Input()
        if not Input.grabbed(): sys.exit("Could not catch the input of the device.")
    tell("#OPEN")
    print("connected", flush=True)
    while d.prop("Connected"):
        try: messages = d.read(0.01)
        except OSError: break
        for message in messages: tell(json.dumps(message))
        if caught:
            events = [e for e in caught.events(0) if e[0] != 4]
            if events: print("input", events, flush=True)
        while select.select([app], [], [], 0)[0]:
            data = app.recv(65536)
            if not data: sys.exit()
            buffer += data
        *lines, buffer = buffer.split(b"\n")
        for line in lines:
            message = json.loads(line)
            if usb_role() == "input" and message["t"].startswith("hid.") and message["t"] != "hid.mode" and not Input.grabbed():
                sys.exit("Input of the device is not caught, stopping.")
            try: d.send_raw(line + b"\n")
            except OSError: break
    if caught: caught.close()
    d.close()
    tell("#SEARCHING")
    print("disconnected", flush=True)
