#!/usr/bin/env python3
"""Exercises the firmware on a real AtomS3 Lite. Needs pyserial. Emits only a made-up NEC code."""
import glob, json, sys, time
import serial

port = sys.argv[1] if len(sys.argv) > 1 else (glob.glob("/dev/serial/by-id/*Espressif*") or ["/dev/ttyACM0"])[0]
s = serial.Serial()
s.port, s.baudrate, s.timeout, s.dtr, s.rts = port, 115200, 0.05, False, False
s.write_timeout = 3
s.open()
buf, next_id, failed = b"", 0, 0


def read(seconds, until=None):
    global buf
    out, end = [], time.time() + seconds
    while time.time() < end:
        buf += s.read(4096)
        while b"\n" in buf:
            line, buf = buf.split(b"\n", 1)
            try:
                msg = json.loads(line)
            except ValueError:
                continue
            out.append(msg)
            if until and until(msg):
                return out
    return out


def call(t, wait=2.0, **kw):
    """Sends a request and returns (reply, everything received meanwhile)."""
    global next_id
    next_id += 1
    s.write((json.dumps({"t": t, "id": next_id, **kw}, separators=(",", ":")) + "\n").encode())
    seen = read(wait, lambda m: m.get("id") == next_id)
    return (seen[-1] if seen and seen[-1].get("id") == next_id else None), seen


def check(name, ok, detail=""):
    global failed
    failed += not ok
    print(("ok   " if ok else "FAIL ") + name + (f"  {detail}" if detail and not ok else ""))


def nec(address, command):
    out = [9000, 4500]
    for byte in (address, address ^ 0xFF, command, command ^ 0xFF):
        for i in range(8):
            out += [560, 1690 if byte >> i & 1 else 560]
    return out + [560, 40000]


def close(a, b, tol=90):
    return len(a) == len(b) and all(abs(x - y) <= tol for x, y in zip(a, b))


TEST = {"hz": 38000, "frames": [{"once": nec(0x5A, 0xC3), "rep": [9000, 2250, 560, 96190]}]}
time.sleep(0.5)
s.reset_input_buffer()

# Talking to the chip while it is still starting must not make it deaf.
for i in range(4):
    s.rts = True
    s.rts = False
    time.sleep(0.05 * i)
    answered = False
    try:
        for _ in range(12):
            r, _ = call("hello", wait=0.25)
            answered = answered or bool(r)
    except serial.SerialTimeoutException:
        pass
    check(f"hello during start {i}", answered)
    if not answered:
        sys.exit("The chip does not listen any more.")

info, _ = call("hello")
check("hello", bool(info) and info["t"] == "info" and info["proto"] == 1 and "ir.tx" in info["caps"], info)
saved_led = info["led"]

for mode in ("dip", "flash", "on"):
    r, _ = call("led.set", mode=mode, color="FF6A3D", bri=40)
    check(f"led {mode}", r and r["t"] == "ack", r)
info, _ = call("hello")
check("led state", info["led"] == {"mode": "on", "color": "FF6A3D", "bri": 40}, info["led"])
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
    for i in range(0, len(raw), 2048):
        s.write(raw[i:i + 2048])
    seen = read(1.5, lambda m: m.get("t") == "err")
    check(name, bool(seen) and seen[-1].get("code") == code, seen)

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
    s.write(b'{"t":"ir.keep"}\n')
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

t0 = time.time()
for _ in range(100):
    call("hello")
check("round trip", (time.time() - t0) / 100 < 0.06, (time.time() - t0) / 100)
call("ir.disarm")
call("led.set", **saved_led)
print("FAILED" if failed else "ALL OK", failed)
sys.exit(bool(failed))
