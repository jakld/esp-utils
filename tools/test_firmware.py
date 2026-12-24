#!/usr/bin/env python3
"""Exercises the firmware on a real AtomS3 Lite or T-Embed (see esplink.py for choosing), over this computer's Bluetooth and its USB port.

Emits only a made-up infrared code. Takes the device's keyboard and mouse away from the desktop before
anything is typed. Run it with the "dry-run" firmware first: only that one can open pairing without a finger
on the button, and only then the pairing guard is tested. Afterwards it also works with the normal firmware."""
import atexit, json, os, sys, time

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from esplink import Device, Input, open_pairing, usb_role, wait_role

failed = 0
started = time.time()
d = Device()


def leave():
    """Never leaves a keyboard behind that types on this computer."""
    if usb_role() == "input" and d.tx is not None:
        try: d.call("hid.mode", 1, on=False)
        except OSError: pass


atexit.register(leave)


def read(seconds, until=None):
    out, end = [], time.time() + seconds
    while time.time() < end:
        for message in d.read(max(0, end - time.time())):
            out.append(message)
            if until and until(message): return out
    return out


def call(t, wait=2.0, **kw):
    """Sends a request and returns (reply, everything received meanwhile)."""
    reply, others = d.call(t, wait, **kw)
    return reply, others + ([reply] if reply else [])


def check(name, ok, detail=""):
    global failed
    failed += not ok
    print(f"{time.time() - started:5.1f} " + ("ok   " if ok else "FAIL ") + name + (f"  {detail}" if detail and not ok else ""))


def nec(address, command):
    out = [9000, 4500]
    for byte in (address, address ^ 0xFF, command, command ^ 0xFF):
        for i in range(8):
            out += [560, 1690 if byte >> i & 1 else 560]
    return out + [560, 40000]


def close(a, b, tol=90):
    return len(a) == len(b) and all(abs(x - y) <= tol for x, y in zip(a, b))


TEST = {"hz": 38000, "frames": [{"once": nec(0x5A, 0xC3), "rep": [9000, 2250, 560, 96190]}]}

def prove(name):
    """The device's key, if it signs what it is asked to."""
    from cryptography.exceptions import InvalidSignature
    from cryptography.hazmat.primitives import hashes
    from cryptography.hazmat.primitives.asymmetric import ec
    nonce, asked = os.urandom(32), time.time()
    r, _ = call("auth", 5, nonce=nonce.hex())
    took = time.time() - asked
    try:
        key = ec.EllipticCurvePublicKey.from_encoded_point(ec.SECP256R1(), bytes.fromhex(r["key"]))
        key.verify(bytes.fromhex(r["sig"]), b"EspUtils device 1" + nonce, ec.ECDSA(hashes.SHA256()))
    except (InvalidSignature, KeyError, TypeError, ValueError) as e:
        check(name, False, f"{type(e).__name__} {r}")
        return None
    check(name, took < 2, f"took {took:.1f} s")
    print(f"     answer after {took * 1000:.0f} ms")
    return r["key"], r["sig"]


def set_role(on):
    r, _ = call("hid.mode", on=on)
    d.close()
    ok = r and r["t"] == "ack" and wait_role("input" if on else "serial")
    return ok and d.connect()


# Pairing. Nobody nearby may get in without touching the device.

if d.known() and d.prop("Connected"): d.disconnect()  # Left over from an aborted run.
if usb_role() is None: sys.exit("No device on USB.")
if usb_role() == "input":  # Left over from an aborted run.
    if not d.scan() or not d.connect() or not set_role(False): sys.exit("The device is stuck in the input role. Replug it.")
d.disconnect() if d.path else None
flags = d.scan()
if flags is None: sys.exit("The device does not advertise. Is a phone connected to it?")
test_firmware = "--no-pairing" not in sys.argv and usb_role() == "serial" and open_pairing()
if test_firmware:
    d.forget()
    check("pairing open is advertised", d.scan(want=lambda f: f & 1) is not None)
    refused = d.pair()
    check("pairs while open", refused is None, refused)
    check("connects", d.connect(), getattr(d, "error", ""))
    d.disconnect()
    flags = d.scan()
    check("pairing closes after success", flags == 2, flags)
    d.forget()
    d.scan()
    check("refuses pairing while closed", d.pair() is not None)
    time.sleep(1)
    check("does not serve strangers", not d.connect(4))
    check("stranger did not remove the phone", d.scan(want=lambda f: f & 2) is not None)
    check("opens for the next phone", open_pairing())
    d.forget()
    d.scan(want=lambda f: f & 1)
    check("same phone pairs again", d.pair() is None)
if not d.connect(): sys.exit(f"No connection: {getattr(d, 'error', '')}. Pair with the test firmware first.")

info, _ = call("hello")
check("hello", bool(info) and info["t"] == "info" and info["proto"] == 2 and "ir.tx" in info["caps"], info)
saved_led = info["led"]

# The app recognises the device by its key.
check("has an identity", "auth" in info["caps"])
first, second = prove("proves its identity"), prove("and again")
if first and second:
    check("same key, another signature", first[0] == second[0] and first[1] != second[1])
for nonce in (None, "", "00" * 31, "00" * 33, "zz" * 32, "+1" * 32, 5):
    r, _ = call("auth", nonce=nonce)
    check(f"identity rejects {str(nonce)[:6]}", r and r.get("code") == "bad_nonce", r)

# Wi-Fi shares the antenna with Bluetooth: the phone has to stay connected.
check("can look for Wi-Fi", "wifi" in info["caps"])
for i in range(3):
    r, _ = call("wifi.scan", 12)
    nets = (r or {}).get("nets", [])
    check(f"Wi-Fi networks {i}", bool(nets) and all(1 <= n["ch"] <= 14 and -110 < n["rssi"] < 0 for n in nets), r)
d.send("wifi.scan", id=900)
r, _ = call("wifi.scan")
check("one search at a time", r and r.get("code") == "busy", r)
check("answers during the search", (call("hello")[0] or {}).get("t") == "info")
check("the first search finishes", any(m["t"] == "wifi.nets" for m in read(12, lambda m: m["t"] == "wifi.nets")))

for mode in ("dip", "flash", "on"):
    r, _ = call("led.set", mode=mode, color="FF6A3D", bri=40)
    check(f"led {mode}", r and r["t"] == "ack", r)
info, _ = call("hello")
check("led state", {**info["led"], "fx": 0} == {"mode": "on", "color": "FF6A3D", "bri": 40, "fx": 0}, info["led"])
for kw, code in (({"mode": "x"}, "bad_mode"), ({"color": "GG0000"}, "bad_color"), ({"bri": 256}, "bad_brightness"), ({"bri": -1}, "bad_brightness")):
    r, _ = call("led.set", **kw)
    check(f"led rejects {kw}", r and r.get("code") == code, r)

r, _ = call("ir.disarm")
r, _ = call("ir.send")
check("send without signal", r and r.get("code") == "not_armed", r)
bad = [{}, {"hz": 38000, "frames": []}, {"hz": 1, "frames": [{"once": [1, 1]}]}, {"frames": [{"once": [500]}]}, {"frames": [{"once": [0, 5]}]},
       {"frames": [{"once": [90000, 5]}]}, {"frames": [{"once": ["a", 5]}]}, {"frames": [{"once": [500, 500] * 700}]}, {"frames": [{"once": [-5, 5]}]}, "x", 7]
for i, sig in enumerate(bad):
    r, _ = call("ir.send", sig=sig)
    check(f"bad signal {i}", r and r.get("code") == "bad_signal", r)
r, _ = call("nope")
check("unknown type", r and r.get("code") == "unknown_type", r)
for name, raw, code in (("garbage", b"\x00\xff{{{\n", "bad_json"), ("nesting", b"[" * 200 + b"\n", "bad_json"), ("no type", b'{"a":1}\n', "bad_json"), ("too long", b"x" * 40000 + b"\n", "too_long"), ("lost line end", b'{"t":"hel', "bad_json")):
    d.send_raw(raw)
    seen = read(2.5, lambda m: m.get("t") == "err")
    # A flood may overflow the buffer and lose bytes. What counts is that the device complains and goes on.
    check(name, bool(seen) and seen[-1].get("code") in (code, "bad_json"), seen)
    read(1.2)
    check(f"works after {name}", (call("hello")[0] or {}).get("t") == "info")

r, seen = call("test.loopback", sig=TEST)
check("loopback waveform", r and close(r.get("raw", []), TEST["frames"][0]["once"][:-1]), r)
long = {"hz": 40000, "frames": [{"once": [600, 1200] * 300 + [600, 40000]}]}
r, _ = call("test.loopback", sig=long)
check("loopback 301 symbols", r and close(r.get("raw", []), long["frames"][0]["once"][:-1]), r and len(r.get("raw", [])))

r, seen = call("ir.send", sig=TEST)
seen += read(0.5, lambda m: m.get("phase") == "end")
check("send", r["t"] == "ack" and seen[-1].get("n") == 1, seen)
r, seen = call("ir.send", sig={**TEST, "min": 2})
seen += read(1, lambda m: m.get("phase") == "end")
check("send with minimum repeats", seen[-1].get("n") == 3, seen)

call("ir.arm", sig=TEST)
_, seen = call("test.button", down=True)
time.sleep(0.6)
_, more = call("test.button", down=False)
seen += more + read(0.6, lambda m: m.get("phase") == "end")
end = [m for m in seen if m.get("phase") == "end"]
check("button events", [m["down"] for m in seen if m["t"] == "button"] == [True, False], seen)
check("button hold repeats", end and end[0]["src"] == "button" and 4 <= end[0]["n"] <= 9, end)

t0 = time.time()
call("ir.hold")
seen = read(3, lambda m: m.get("phase") == "end")
check("hold ends without keep-alive", seen and time.time() - t0 < 1.3, (time.time() - t0, seen))
call("ir.hold")
for _ in range(8):
    d.send("ir.keep")
    early = read(0.2, lambda m: m.get("phase") == "end")
    if any(m.get("phase") == "end" for m in early):
        break
check("keep-alive extends hold", not any(m.get("phase") == "end" for m in early), early)
call("ir.release")
check("release ends hold", any(m.get("phase") == "end" for m in read(0.4, lambda m: m.get("phase") == "end")))
seen = []
for _ in range(5):
    seen += call("ir.send")[1]
seen += read(1)
check("rapid taps all sent", sum(m.get("phase") == "end" for m in seen) == 5, seen)

r, _ = call("ir.learn", pin=9)
check("learn rejects pin", r and r.get("code") == "bad_pin", r)
r, _ = call("ir.learn", timeout=8000)
check("learn starts", r and r["t"] == "ack", r)
_, seen = call("test.receiver", sig=TEST)
seen += read(1, lambda m: m.get("t") == "ir.learned")
learned = [m for m in seen if m["t"] == "ir.learned"]
check("learned signal", learned and close(learned[0]["raw"], TEST["frames"][0]["once"][:-1]), seen)
call("ir.learn", timeout=600)
seen = read(1.5, lambda m: m.get("t") == "ir.learn_timeout")
check("learn timeout", seen and seen[-1]["t"] == "ir.learn_timeout", seen)


# Every protocol the app can send, measured while Bluetooth is busy. On an unconnected pin.
worst_all = 0
for line in open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "ir_waves.jsonl")):
    sig = json.loads(line)
    name = sig.pop("name")
    for frame in sig["frames"]:
        d.send("test.loopback", id=9000, sig={**sig, "frames": [frame]})
        for _ in range(12): d.send("ir.keep")
        seen = read(2, lambda m: m.get("id") == 9000)
        raw, want = (seen[-1].get("raw", []) if seen else []), frame["once"][:-1]
        worst = max((abs(x - y) for x, y in zip(raw, want)), default=9999)
        worst_all = max(worst_all, worst)
        check(f"waveform {name}", len(raw) == len(want) and worst < 60, (len(raw), len(want), worst))
print(f"     largest deviation {worst_all} us")

times = []
for _ in range(60):
    t0 = time.time()
    call("hello")
    times.append(time.time() - t0)
check("round trip", sorted(times)[30] < 0.06, sorted(times)[30])
call("ir.disarm")
call("led.set", **saved_led)

# Keyboard and mouse.

KEY, REL = 1, 2
for name, fields in (("keys", {"keys": [4]}), ("mouse", {"x": 1}), ("media", {"use": 0xCD}), ("type", {"keys": [0, 4]})):
    r, _ = call(f"hid.{name}", **fields)
    check(f"hid.{name} refused while off", r and r.get("code") == "hid_off", r)


d.send("hid.mode", on=True)
call("hid.mode", on=False)
time.sleep(0.4)
check("changing one's mind keeps the role", usb_role() == "serial" and call("hello")[0]["hid"]["on"] is False)
check("becomes an input device", set_role(True))
info, _ = call("hello")
check("state says so", info["hid"] == {"on": True, "host": True, "caps": False}, info["hid"])
check("remembers the LED", info["led"] == saved_led, info["led"])
inp = Input()


def keys(events): return [(code, value) for kind, code, value in events if kind == KEY]
def moved(events, axis): return sum(v for kind, code, v in events if kind == REL and code == axis)


call("hid.keys", mod=0, keys=[4])
time.sleep(0.05)
call("hid.keys", mod=0, keys=[])
check("key down and up", keys(inp.events()) == [(30, 1), (30, 0)])
call("hid.keys", mod=5, keys=[76])
call("hid.keys", keys=[])
got = keys(inp.events())
check("Ctrl+Alt+Del", sorted(got[:3]) == [(29, 1), (56, 1), (111, 1)] and sorted(got[3:]) == [(29, 0), (56, 0), (111, 0)], got)
t0 = time.time()
call("hid.keys", keys=[4])
got = keys(inp.events(1.3))
check("held key is let go without keep-alive", got[-1:] == [(30, 0)] and time.time() - t0 < 3.2, got)
call("hid.mouse", b=1)
for _ in range(8):
    d.send("hid.keep")
    time.sleep(0.2)
got = keys(inp.events(0.1))
check("keep-alive holds the mouse button", got == [(272, 1)], got)
call("hid.release")
check("release", keys(inp.events()) == [(272, 0)])
for x, y in ((1, 0), (-300, 7), (2000, -2000), (127, -127)):
    call("hid.mouse", x=x, y=y)
    got = inp.events()
    check(f"moves {x},{y}", (moved(got, 0), moved(got, 1)) == (x, y), got)
got = []
for i in range(100):
    d.send("hid.mouse", x=3, y=-2)
    got += inp.events(0)  # Linux itself drops events that nobody fetches.
got += inp.events(0.5)
check("no movement gets lost", (moved(got, 0), moved(got, 1)) == (300, -200), (moved(got, 0), moved(got, 1)))
call("hid.mouse", b=1)
call("hid.keys", keys=[4])
got = []
for i in range(12):
    d.send("hid.mouse", x=2000 if i % 2 else -2000)
    got += keys(inp.events(0))  # Linux drops events that nobody reads in time.
call("hid.mouse", b=0)
call("hid.keys", keys=[])
got += keys(inp.events(0.4))
check("a full queue does not keep anything down", got[-2:] in ([(272, 0), (30, 0)], [(30, 0), (272, 0)]) and len(got) == 4, got)
call("hid.mouse", w=-3, h=2)
got = inp.events()
check("scrolls", (moved(got, 8), moved(got, 6)) == (-3, 2), got)
call("hid.media", use=0xE9)
check("volume key", keys(inp.events()) == [(115, 1), (115, 0)])
r, _ = call("hid.type", keys=[n for i in range(200) for n in (2 * (i % 2), 4 + i % 26)])
got, done = [], None
t0 = time.time()
while done is None and time.time() - t0 < 8:
    got += keys(inp.events(0.05))
    done = d.until("hid.typed", 0.05)
got += keys(inp.events())
pressed = [c for c, v in got if v == 1 and c != 42]
usages = [30, 48, 46, 32, 18, 33, 34, 35, 23, 36, 37, 38, 50, 49, 24, 25, 16, 19, 31, 20, 22, 47, 17, 45, 21, 44]
check("types 200 keys in order", done is not None and pressed == [usages[i % 26] for i in range(200)], len(pressed))
print(f"     {200 / (time.time() - t0):.0f} keys per second")
call("hid.type", keys=[0, 5] * 400)
r, _ = call("hid.type", keys=[0, 5] * 300)
check("typing queue is limited", r and r.get("code") == "busy", r)
call("hid.release")
stopped = d.until("hid.typed", 0.5)
check("stopped typing is reported", stopped and stopped.get("ok") is False, stopped)
inp.events()
check("typing can be stopped", inp.events(0.2) == [])
for bad in ({"keys": [0]}, {"keys": [0, 300]}, {"keys": []}, {"keys": ["a", 1]}):
    check(f"hid.type rejects {bad}", (call("hid.type", **bad)[0] or {}).get("code") == "bad_key")
check("hid.keys rejects", (call("hid.keys", keys=[1, 2, 3, 4, 5, 6, 7])[0] or {}).get("code") == "bad_key")
check("hid.mouse rejects", (call("hid.mouse", x="a")[0] or {}).get("code") == "bad_mouse")
check("infrared still works", (call("ir.send", sig=TEST)[0] or {}).get("t") == "ack")

call("hid.keys", keys=[4])
call("hid.mouse", b=1)
got = keys(inp.events(0.05))
t0 = time.time()
d.disconnect()
got += keys(inp.events(0.8))
check("lost connection lets everything go", (30, 0) in got and (272, 0) in got, got)
check("stays an input device", usb_role() == "input")
d.scan()
check("reconnects", d.connect(), getattr(d, "error", ""))
inp.close()

for i in range(3):
    check(f"back to serial {i}", set_role(False))
    if i < 2: check(f"input again {i}", set_role(True))
last = prove("identity after restarts")
check("still the same key", first and last and first[0] == last[0])
check("off at the end", (call("hello")[0] or {}).get("hid", {}).get("on") is False)
d.disconnect()
print("FAILED" if failed else "ALL OK", failed)
sys.exit(bool(failed))
