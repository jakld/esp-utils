#!/usr/bin/env python3
"""Exercises what only the T-Embed CC1101 Plus has, over this computer's Bluetooth. Run test_firmware.py for the rest.

Radio is tested with a made-up code at the lowest power. Silent and without a recording unless called with --sound.
The card gets one test file inside /EspUtils, which is deleted again. Usage: KIND=t-embed USB=<serial> test_t_embed.py"""
import base64, os, random, sys, time

os.environ.setdefault("KIND", "t-embed")
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from esplink import Device, open_pairing

failed = 0
started = time.time()
loud = "--sound" in sys.argv
d = Device()


def check(name, ok, detail=""):
    global failed
    failed += not ok
    print(f"{time.time() - started:5.1f} " + ("ok   " if ok else "FAIL ") + name + (f"  {detail}" if detail != "" and not ok else ""))
    return ok


def call(t, wait=4.0, **kw):
    return d.call(t, wait, **kw)[0] or {"t": "nothing"}


def refused(name, code, t, **kw):
    r = call(t, **kw)
    check(f"{name} refused", r.get("code") == code, r)


def ok(name, t, **kw):
    r = call(t, **kw)
    return check(name, r["t"] == "ack", r)


def collect(type, seconds, stop=lambda found: False):
    found, end = [], time.time() + seconds
    while time.time() < end and not stop(found):
        found += [m for m in d.read(max(0, min(0.5, end - time.time()))) if m["t"] == type]
    return found


check("advertises as T-Embed", d.scan(10) is not None)
if not d.prop("Paired"):
    if not open_pairing() or d.scan(10, lambda flags: flags & 1) is None or d.pair(): sys.exit("cannot pair")
check("connects", d.connect(), getattr(d, "error", ""))
info = call("hello")
wanted = {"button", "led", "ir.tx", "ir.learn", "hid", "ring", "knob", "screen", "power", "fav", "wifi", "mic", "sound", "sd", "sub", "nrf", "nfc"}
check("all parts found", wanted <= set(info["caps"]), wanted - set(info["caps"]))
print("     missing:", sorted(wanted - set(info["caps"])), " battery:", info["power"])
check("battery readable", 0 <= info["power"].get("pct", -1) <= 100 and 3000 < info["power"]["mv"] < 4400, info["power"])
check("charges with at most 600 mA", info["power"]["ma"] <= 620, info["power"])

# Ring, display, settings
before = info["led"]
for fx in ("breathe", "comet", "rainbow", "knob", "solid"): ok(f"effect {fx}", "led.set", fx=fx)
refused("unknown effect", "bad_effect", "led.set", fx="strobe")
ok("ring restored", "led.set", **before)
old = info["screen"]
ok("display text", "screen.set", text="Prüfung äöü")
check("display text kept", call("hello")["screen"]["text"] == "Prüfung äöü")
refused("brightness 0", "bad_brightness", "screen.set", bri=0)
ok("display restored", "screen.set", **old)
refused("knob mode", "bad_mode", "knob.set", mode="x")
refused("sleep time", "bad_time", "power.set", sleep=-1)

# Radio
te = 350
bits = "010110100101101001011010"
code = [x for b in bits for x in ((te, 3 * te) if b == "0" else (3 * te, te))] + [te, 31 * te]
sig = {"hz": 433920000, "raw": code, "rep": 2, "tag": 7}
refused("315 MHz", "band", "sub.send", sig={**sig, "hz": 315000000})
refused("869 MHz", "band", "sub.send", sig={**sig, "hz": 869525000})
refused("broken signal", "bad_signal", "sub.send", sig={**sig, "raw": code[:-1]})
random.seed(3)
rolling = [x for _ in range(66) for x in random.choice(((400, 800), (800, 400)))]
refused("rolling code", "rolling", "sub.send", sig={**sig, "raw": rolling})
socket = [250, 2500] + [x for _ in range(64) for x in random.choice(((250, 250), (250, 1250)))] + [250, 10000]
power = info["sub"]["power"]
ok("lowest power", "sub.set", power=0)
ok("sends", "sub.send", sig=sig)
sent = collect("sub.sent", 2, lambda f: any(m["phase"] == "end" for m in f))
check("frames sent", sent and sent[-1].get("n") == 2 and sent[-1]["tag"] == 7, sent)
ok("long fixed code", "sub.send", sig={**sig, "raw": socket, "rep": 1})
collect("sub.sent", 1, lambda f: any(m["phase"] == "end" for m in f))
ok("power restored", "sub.set", power=power)
ok("radio spectrum", "sub.scan", **{"from": 433050000, "to": 434790000})
sweeps = collect("sub.spectrum", 3, lambda f: len(f) >= 3)
check("sweeps arrive", len(sweeps) >= 3 and all(-130 < v < 0 for v in sweeps[0]["rssi"]), len(sweeps))
ok("switches to listening", "sub.listen", hz=868350000, timeout=5000)
levels = collect("sub.level", 1.5)
check("levels arrive", len(levels) > 5, len(levels))
ok("listening off", "sub.listen", on=False)
refused("listening on 500 MHz", "band", "sub.listen", hz=500000000)

# 2.4 GHz and Wi-Fi
if "nrf" in info["caps"]:
    ok("2.4 GHz spectrum", "nrf.scan")
    seen = collect("nrf.spectrum", 5, lambda f: len(f) >= 4)
    check("spectra arrive", len(seen) >= 4 and len(seen[0]["level"]) == 126, len(seen))
    check("something is there", any(any(m["level"]) for m in seen))
    ok("2.4 GHz off", "nrf.scan", on=False)
nets = call("wifi.scan", 12)
check("Wi-Fi networks", nets["t"] == "wifi.nets", nets["t"])
print("     networks:", len(nets.get("nets", [])))

# NFC
if "nfc" in info["caps"]:
    ok("NFC scan", "nfc.scan")
    tags = collect("nfc.tag", 1.5)
    print("     tags:", [(t["type"], t["size"]) for t in tags])
    refused("broken content", "bad_data", "nfc.write", ndef="ABC")
    ok("acts as a tag", "nfc.emulate", ndef="D101085504612E6465")
    time.sleep(1)
    check("still answers", call("hello")["t"] == "info")
    ok("NFC off", "nfc.stop")

# Microphone: loudness only
ok("microphone", "mic.listen")
seen = collect("mic.level", 3, lambda f: len(f) >= 12)
check("loudness arrives", len(seen) >= 12 and len(seen[0]["bands"]) == 24, len(seen))
print("     loudness:", [m["db"] for m in seen[:12]])
ok("microphone off", "mic.listen", on=False)
check("microphone is off", bool(collect("mic.idle", 2, lambda f: f)))

# Speaker
volume = 25 if loud else 0
ok("tones", "sound.tone", tones=[[880, 120], [0, 60], [1320, 160]], vol=volume)
check("tones end", bool(collect("sound.idle", 3, lambda f: f)))
refused("bad tone", "bad_tone", "sound.tone", tones=[[99999, 10]])

# Card
card = call("fs.info")
if card["t"] == "err":
    check("card", card["code"] == "no_card", card)
    print("     no card")
else:
    print("     card MB:", card["total"], card["used"])
    listing = call("fs.list", path="/")
    check("listing", isinstance(listing.get("items"), list), listing)
    print("     entries:", len(listing.get("items", [])))
    path = f"/EspUtils/test-{int(time.time())}.bin"
    data = random.randbytes(7000)
    refused("writing elsewhere", "read_only", "fs.put", path="/test.bin", data="AAAA")
    refused("escaping", "bad_path", "fs.put", path="/EspUtils/../x", data="AAAA")
    for at in range(0, len(data), 3000):
        ok(f"writes at {at}", "fs.put", path=path, off=at, data=base64.b64encode(data[at:at + 3000]).decode())
    refused("overwriting", "exists", "fs.put", path=path, off=0, data="AAAA")
    back = b""
    while len(back) < len(data):
        part = call("fs.get", path=path, off=len(back))
        if part["t"] != "fs.get": break
        back += base64.b64decode(part["data"])
    check("reads the same back", back == data, len(back))
    ok("deletes it", "fs.del", path=path)
    refused("deleting elsewhere", "read_only", "fs.del", path="/anything")

# Everything after another at once
for t, kw in (("nrf.scan", {}), ("sub.scan", {}), ("mic.listen", {}), ("nfc.scan", {})): call(t, **kw)
times = []
for _ in range(20):
    t0 = time.time()
    if call("hello")["t"] == "info": times.append(time.time() - t0)
check("answers under load", len(times) == 20 and sorted(times)[10] < 0.25, [round(t, 2) for t in times])
print(f"     typical answer under load: {sorted(times)[len(times) // 2] * 1000:.0f} ms")
for t in ("nrf.scan", "sub.scan", "mic.listen", "nfc.scan"): call(t, on=False)
time.sleep(0.5)
end = call("hello")
check("never restarted", end.get("boot") == info["boot"])
d.disconnect()
print("FAILED" if failed else "ALL OK", failed)
sys.exit(bool(failed))
