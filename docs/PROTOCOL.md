# Bluetooth protocol, version 2

One JSON object per line (`\n`), at most 12 KB, over Bluetooth LE. A line that stops for 1 s without its end is dropped.

| | UUID |
| --- | --- |
| Service | `7e5a0001-9b1f-4c56-a3d2-6d1c4f2b8e10` |
| App → device, write with or without response | `7e5a0002-…` |
| Device → app, notify | `7e5a0003-…` |

Lines are cut into packets of any size. The device drops packets when its 16 KB buffer is full, so end a long line with a write that asks for a response, and wait for the reply.

## Pairing

The device can type on whatever computer it is plugged into, so it only talks to bonded phones over an encrypted link. It accepts a new bond only for 60 s after someone touched it: any press while it knows no phone, or the button held while plugging in. The LED then pulses blue. Outside of that time every pairing attempt ends in a disconnect. Holding the button for 10 s while plugging in makes it forget all phones. It remembers 3 phones, a fourth replaces the oldest. Only LE Secure Connections (Bluetooth 4.2) is accepted. There is one connection at a time.

The advertisement carries manufacturer data for company `0xFFFF`: `E5`, then a byte with bit 0 = pairing is open and bit 1 = knows a phone.

## Messages

Every request may carry an `id`. The answer repeats it: `{"t":"ack","id":1}` or `{"t":"err","id":1,"code":"bad_signal"}`.

### App → device

| `t` | Fields | Meaning |
| --- | --- | --- |
| `hello` | | Answered with `info` |
| `led.set` | `mode` (`on`, `dip`, `flash`), `color` (`RRGGBB`), `bri` (0–255), all optional | Changes the LED, stored in flash 1.5 s after the last change |
| `ir.arm` | `sig` | Selects what the physical button sends. If the signal is refused, nothing is armed |
| `ir.disarm` | | Button sends nothing |
| `ir.send` | `sig` (default: armed signal) | Sends once |
| `ir.hold` | `sig` (default: armed signal) | Sends and repeats until `ir.release`, 700 ms without `ir.keep`, or 15 s. The 15 s limit also applies to the button |
| `ir.keep`, `ir.release` | | See `ir.hold`. `ir.release` does not end a hold started by the button. `ir.keep` is not answered |
| `ir.learn` | `on` (default true), `pin` (1 or 2), `timeout` (500–120000 ms, default 20000) | Listens to a receiver on the Grove port |
| `hid.mode` | `on` | Turns the USB port into keyboard and mouse, or back into the serial port. The device restarts for that and is back after about 2 s. Always off after plugging in |
| `hid.keys` | `mod` (modifier bits), `keys` (up to 6 HID key codes) | The keys that are down right now, not an event. All are let go after 1 s without `hid.keep` or another `hid.keys`, and when the connection is lost |
| `hid.mouse` | `x`, `y` (±2000), `w`, `h` (scrolling, ±127), `b` (button bits, default unchanged) | Movement and buttons. Same time limit for held buttons, `hid.mouse` extends it |
| `hid.media` | `use` (consumer usage, 1–1023) | Presses a media key once |
| `hid.type` | `keys`: modifiers, key, modifiers, key, … | Types one key after the other, at most 512 waiting. `hid.typed` follows when all are out or were dropped |
| `hid.keep`, `hid.release` | | Keeps held keys down (not answered); lets everything go and stops typing |
| `test.loopback` | `sig` | Sends on unconnected GPIO5 and answers with `{"t":"test.loopback","id":…,"raw":[…]}`, what was measured |
| `test.receiver` | `sig` | Emulates a receiver on GPIO1 while learning |
| `test.button` | `down` | Simulates the button |

### Device → app

| `t` | Fields |
| --- | --- |
| `info` | `proto`, `fw`, `board`, `caps`, `led`, `hid` (see `hid.state`), `armed`, `boot` (random number per start). Also sent after connecting |
| `button` | `down` |
| `ir.sent` | `src` (`app`, `button`), `phase` (`start`, `end`), `tag` of the signal, `n` frames |
| `ir.learned` | `raw`: timings in µs, starting with a mark |
| `ir.learn_timeout` | |
| `hid.state` | `on`, `host` (a computer recognised the device and is awake), `caps` (its caps lock). Sent on every change |
| `hid.typed` | `ok`: false if typing was stopped or the computer went away |

`caps` lists what the firmware can do (`button`, `led`, `ir.tx`, `ir.learn`, `hid`). New features add their own message prefix and capability.

## Signal

```json
{"hz": 38000, "duty": 33, "min": 0, "frames": [{"once": [9000, 4500, 560, 40000], "rep": [9000, 2250, 560, 96000]}]}
```

`once` and `rep` alternate mark and space in µs and end with the gap. `rep` is sent while held; without it `once` repeats. `min` repeats belong to every press. An optional `tag` (0 to 2³¹−1) comes back in `ir.sent`, so the app knows which signal went out. Several `frames` are cycled per press (toggle bit of RC5/RC6). Limits: 1–4 `frames`, 1200 entries in total, marks up to 30 ms, spaces up to 500 ms, 1.5 s per frame, `hz` 20000–60000, `duty` 10–50, `min` 0–10.

## Keyboard and mouse

The chip has one USB port for two roles. As a serial port it is `303a:1001`, which is needed for flashing. As keyboard, mouse and media keys it is `303a:0002`. Key codes are positions on a US keyboard, the computer's layout decides about the character. The app does that translation.

`hid.*` answers `hid_off` in the serial role, `no_host` when no computer is there or it is asleep (nothing is kept for later, but it is woken up), `busy` when too much is waiting, `bad_key`, `bad_mouse` or `bad_mode`.
