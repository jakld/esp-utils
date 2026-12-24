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

The advertisement carries manufacturer data for company `0xFFFF`: `E5`, then a byte with bit 0 = pairing is open and bit 1 = knows a phone, then the kind of device: 1 = AtomS3 Lite, 2 = T-Embed CC1101 Plus. Firmware 2.0.0 leaves the last byte out and is an AtomS3 Lite.

On the T-Embed, pairing opens with a press of the knob while it knows no phone, or in its menu (hold the side key), which can also forget all phones.

## Identity

An address and a name can be copied. So that the app does not type into a device that only pretends to be the user's, each device has a P-256 key pair. It is made when it is asked for the first time, and the private key never leaves the device. Capability: `auth`.

After `info`, the app sends `{"t":"auth","id":1,"nonce":"…"}` with 32 random bytes in hex. The device answers `{"t":"auth","id":1,"key":"…","sig":"…"}`: the public key as an uncompressed point, and the DER signature (ECDSA with SHA-256) of the text `EspUtils device 1` followed by the 32 bytes, both in hex. Errors: `bad_nonce`, `storage`, `failed`.

- The app remembers the first key it sees for each kind of device. Another key needs the user's consent. Until then the app sends nothing but `hello` and `auth`.
- The answer only counts for the connection it came through.
- The device answers bonded phones over an encrypted link only, so an impostor cannot have the real one answer for it.
- Firmware 2.0.0 has no key. The app accepts that until it has seen a key for this kind of device, and says so before the keyboard is turned on.
- Writing the firmware file to address `0x0` erases the key along with all settings. Uploading with PlatformIO keeps it.

What this does not cover: somebody who is nearby and imitates the device during the very first connection, somebody who has the device in their hands (the key is not encrypted in flash), and another phone that is paired with it.

## Messages

Every request may carry an `id`. The answer repeats it: `{"t":"ack","id":1}` or `{"t":"err","id":1,"code":"bad_signal"}`.

### App → device

| `t` | Fields | Meaning |
| --- | --- | --- |
| `hello` | | Answered with `info` |
| `auth` | `nonce` (64 hex digits) | Proves the [identity](#identity) of the device |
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
| `wifi.scan` | | Lists the Wi-Fi networks around, answered with `wifi.nets`. Never joins one |
| `test.button` | `down` | Simulates the button. Only in test builds |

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
| `wifi.nets` | `nets`: up to 40 with `ssid`, `ch`, `rssi`, `sec`, strongest first |

`caps` lists what the firmware can do (`button`, `led`, `ir.tx`, `ir.learn`, `hid`, `auth`, `wifi`). New features add their own message prefix and capability. The [T-Embed](#t-embed-cc1101-plus) has more.

## T-Embed CC1101 Plus

Everything above works the same, with a built-in IR receiver (`pin` is not needed). `caps` adds `ring`, `knob`, `screen`, `power`, `fav`, `mic`, `sound`, `sd`, and `sub`, `nrf`, `nfc` if the chip answers. `info` adds `power`, `screen`, `knob` (mode), `fav` (revision), `sub` and `led.fx`.

### App → device

| `t` | Fields | Meaning |
| --- | --- | --- |
| `led.set` | also `fx` (`solid`, `breathe`, `comet`, `rainbow`, `knob`) | Effect of the ring |
| `ir.arm` | also `name`, `from` (the remote) | The first thing the knob offers, before the favourites. A press of the knob sends what is chosen. Arming the same signal again does not change what is chosen |
| `screen.set` | `bri` (1–16), `text` (up to 120 bytes), `lang` (`de`, `en`), `time` (local time in seconds since 1970), all optional | Display |
| `power.set` | `sleep` (0–240 minutes, 0 = never) | Switches off after that long without use, only on battery |
| `power.off` | | Switches off, the side key wakes it |
| `knob.set` | `mode` (`volume`, `scroll`, `slides`) | What the knob does while the device is a keyboard |
| `fav.clear`, `fav.add`, `fav.save` | `fav.add`: `name`, `from` (the remote, optional) and `ir` or `sub` (a signal), names at most 60 bytes. `fav.save`: `rev` | Replaces the favourites that the knob chooses and sends, at most 24. Stored with `fav.save`; the revision comes back in `info` |
| `sub.send`, `sub.hold` | `sig` | Sends by radio, once or until `sub.release` or 700 ms without `sub.keep`. Never longer than 4 s |
| `sub.keep`, `sub.release` | | Like `ir.keep` and `ir.release` |
| `sub.listen` | `on`, `hz`, `timeout` (500–300000 ms) | Listens for remotes (OOK) on one frequency |
| `sub.scan` | `on`, `from`, `to` (Hz, at most 150 MHz apart) | Measures the strength across a band until stopped |
| `sub.set` | `power` (0–2) | Transmission power |
| `nrf.scan` | `on` | Measures how busy 2400–2525 MHz is. Strength only, nothing is received |
| `nfc.scan` | `on` | Waits for tags |
| `nfc.write` | `ndef` (hex) | Writes to the next tag, if it is empty or holds NDEF: NTAG, Ultralight, MIFARE Classic 1K. Of Classic keys only the published ones are used (blank cards, NFC Forum) |
| `nfc.emulate` | `on`, `ndef` (hex) | Acts as a read-only tag (type 4) |
| `nfc.stop` | | Ends any of the three |
| `mic.listen` | `on`, `rec` | Measures the level, with `rec` also records to `/EspUtils`. Display and ring show it the whole time, and the microphone only opens once they do |
| `sound.tone` | `tones` (list of `[hz, ms]`), `vol` (0–100) | |
| `sound.play` | `path` (WAV on the card), `vol` | |
| `sound.find` | `vol` | Beeps and flashes |
| `sound.stop` | | |
| `fs.info` | | Answered with the size of the card |
| `fs.list` | `path`, `from` | Answered with `items` (`n` name, `d` folder, `s` size) and `next` if there are more |
| `fs.get` | `path`, `off` | Answered with `size`, `off` and `data` (Base64, 3072 bytes at most) |
| `fs.put` | `path`, `off`, `data` | Writes a new file piece by piece, only in `/EspUtils`. Existing files are never overwritten, and pieces only continue the upload that began last. `busy` while recording, like `fs.del` |
| `fs.del` | `path` | Only in `/EspUtils` |
| `test.screen`, `test.knob`, `test.menu` | `y`, `rows` / `d` / `item` | For the hardware test, only in test builds |

### Device → app

| `t` | Fields |
| --- | --- |
| `power.state` | `pct`, `mv`, `ma` (positive: charging), `min` (minutes left), `usb`, `chg`, `full`, `sleep` |
| `knob` | `d`: steps, positive to the right |
| `key` | `long`: the side key |
| `sub.sent` | like `ir.sent` |
| `sub.signal` | `hz`, `rssi`, `raw`, `rolling`: looks like a changing code |
| `sub.level` | `rssi` while listening |
| `sub.spectrum` | `from`, `to`, `rssi`: 96 values in dBm |
| `nrf.spectrum` | `level`: 126 values 0–255, one per MHz |
| `nfc.tag` | `uid`, `sak`, `atqa`, `type`, `size`, `writable`, `ndef` |
| `nfc.written` | `ok`, `code` |
| `nfc.read` | Someone read the emulated tag |
| `mic.level` | `db`, `bands`: 24 values 0–255 |
| `mic.idle` | `file` after recording, `error` |
| `sound.idle` | `error` |
| `sub.idle`, `nrf.idle`, `nfc.idle` | The module stopped |

A radio signal is `{"hz": 433920000, "raw": [350, 1050, …], "rep": 5, "tag": 1}`: 8–1200 entries, on and off alternating, at least 40 µs each, 1–20 repeats, at most 1 s per repeat. The firmware only sends in 433.05–434.79 MHz and 868.0–868.6 MHz and answers `band` otherwise. It also keeps the share of time that is allowed there, and refuses changing codes with `rolling`.

Codes: `busy` (the module or the shared bus is in use), `no_chip`, `no_card`, `band`, `full`, `storage`, `exists`, `read_only`, `protected`, `lost` (tag gone), `not_ndef`, `not_empty` (a card with something else on it), `wrong_type`, `too_long`, `not_written`, `not_found`, `failed`, and `bad_…` for wrong fields.

## Signal

```json
{"hz": 38000, "duty": 33, "min": 0, "frames": [{"once": [9000, 4500, 560, 40000], "rep": [9000, 2250, 560, 96000]}]}
```

`once` and `rep` alternate mark and space in µs and end with the gap. `rep` is sent while held; without it `once` repeats. `min` repeats belong to every press. An optional `tag` (0 to 2³¹−1) comes back in `ir.sent`, so the app knows which signal went out. Several `frames` are cycled per press (toggle bit of RC5/RC6). Limits: 1–4 `frames`, 1200 entries in total, marks up to 30 ms, spaces up to 500 ms, 1.5 s per frame, `hz` 20000–60000, `duty` 10–50, `min` 0–10.

## Keyboard and mouse

The chip has one USB port for two roles. As a serial port it is `303a:1001`, which is needed for flashing. As keyboard, mouse and media keys it is `303a:0002`. Key codes are positions on a US keyboard, the computer's layout decides about the character. The app does that translation.

`hid.*` answers `hid_off` in the serial role, `no_host` when no computer is there or it is asleep (nothing is kept for later, but it is woken up), `busy` when too much is waiting, `bad_key`, `bad_mouse` or `bad_mode`.
