# USB protocol, version 1

One JSON object per line (`\n`), at most 12 KB, over the ESP32-S3's built-in USB serial port (`303a:1001`). Baud rate does not matter. A line that stops for 300 ms without its end is dropped. The host must open the port with DTR and RTS off, otherwise the chip may reset.

Every request may carry an `id`. The answer repeats it: `{"t":"ack","id":1}` or `{"t":"err","id":1,"code":"bad_signal"}`.

## App → device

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
| `test.loopback` | `sig` | Sends on unconnected GPIO5 and answers with `{"t":"test.loopback","id":…,"raw":[…]}`, what was measured |
| `test.receiver` | `sig` | Emulates a receiver on GPIO1 while learning |
| `test.button` | `down` | Simulates the button |

## Device → app

| `t` | Fields |
| --- | --- |
| `info` | `proto`, `fw`, `board`, `caps`, `led`, `armed`, `boot` (random number per start). Also sent after boot |
| `button` | `down` |
| `ir.sent` | `src` (`app`, `button`), `phase` (`start`, `end`), `tag` of the signal, `n` frames |
| `ir.learned` | `raw`: timings in µs, starting with a mark |
| `ir.learn_timeout` | |

`caps` lists what the firmware can do (`button`, `led`, `ir.tx`, `ir.learn`). New features add their own message prefix and capability.

## Signal

```json
{"hz": 38000, "duty": 33, "min": 0, "frames": [{"once": [9000, 4500, 560, 40000], "rep": [9000, 2250, 560, 96000]}]}
```

`once` and `rep` alternate mark and space in µs and end with the gap. `rep` is sent while held; without it `once` repeats. `min` repeats belong to every press. An optional `tag` (0 to 2³¹−1) comes back in `ir.sent`, so the app knows which signal went out. Several `frames` are cycled per press (toggle bit of RC5/RC6). Limits: 1–4 `frames`, 1200 entries in total, marks up to 30 ms, spaces up to 500 ms, 1.5 s per frame, `hz` 20000–60000, `duty` 10–50, `min` 0–10.
