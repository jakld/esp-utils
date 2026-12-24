# EspUtils

An Android app for two small ESP32 devices. It turns the [M5Stack AtomS3 Lite](https://docs.m5stack.com/en/core/AtomS3%20Lite) and the [LilyGO T-Embed CC1101 Plus](https://lilygo.cc/products/t-embed-cc1101-plus) into a universal remote, and into a wireless keyboard and mouse for any computer you plug them into. On the T-Embed it also uses radio, NFC, microphone, speaker, display and memory card.

Swipe the 3D model to switch between the devices. Both can be connected at once.

No internet permission, no account. The app talks to the devices over Bluetooth, so they can be anywhere nearby.

<p>
  <img src="docs/images/home.png" width="32%" alt="The T-Embed CC1101 Plus on the start screen">
  <img src="docs/images/home-atom.png" width="32%" alt="The AtomS3 Lite on the start screen">
  <img src="docs/images/light.png" width="32%" alt="Light settings around the model">
</p>
<p>
  <img src="docs/images/radio.png" width="32%" alt="Radio remotes">
  <img src="docs/images/spectrum.png" width="32%" alt="How busy 2.4 GHz is">
  <img src="docs/images/remote.png" width="32%" alt="A TV remote">
</p>
<p>
  <img src="docs/images/touchpad.png" width="32%" alt="Touchpad with a light trail">
  <img src="docs/images/keyboard.png" width="32%" alt="Keyboard with the keys a phone does not have">
  <img src="docs/images/send.png" width="32%" alt="Sending a signal">
</p>

## Features of both

- **Keyboard and mouse:** the device becomes a USB input device for whatever it is plugged into, without software on that computer. Touchpad, live typing with German or US layout, slide control, media keys and saved texts. It is off after plugging in, until you turn it on in the app.
- **Send button for infrared.** Press to send, hold to repeat. The button on the device sends the same signal.
- **Remotes**, from four sources:
  - **Database:** 976 remotes for TVs, audio, projectors and LED lights, all offline.
  - **Code search:** tries the codes of a brand one by one until your device reacts.
  - **Learn:** records your own remote. The T-Embed has a receiver. The AtomS3 Lite needs one on the Grove port, for example the M5Stack Unit IR (U002).
  - **Import** of `.ir` files in the Flipper Zero format. Remotes can be shared in the same format.
- **Light:** colour, brightness, and one of three modes: always on, off while sending, on while sending. The app takes on the colour of the LED.
- **Wi-Fi networks** nearby, with channel and strength.
- Protocols: NEC (also extended and 42 bit), Samsung32, RC5, RC5X, RC6, SIRC 12/15/20, Kaseikyo, RCA, Pioneer, and raw timings.
- English and German. Android 8.0 or newer; the wave distortion needs Android 13.

## More on the T-Embed

- **Radio:** records remotes for sockets, lights and bells at 433 and 868 MHz, saves and sends them, and imports `.sub` files in the Flipper Zero format. It only sends in 433.05–434.79 and 868.0–868.6 MHz, for four seconds at most. Changing codes, as used by cars and garages, are recognised but not sent.
- **NFC:** reads tags, writes links, texts and Wi-Fi access to your own, and acts as a tag with them. The antenna is on the side with the memory card.
- **Spectrum:** how busy 2.4 GHz, 433 and 868 MHz are.
- **Sound:** level and pitches live, recording to the memory card, tones, WAV files, and a signal to find the device. While the microphone is on, display and ring always show it.
- **Files:** look at the memory card, fetch files, store new ones. Only the folder `/EspUtils` is ever changed.
- **Display and knob:** clock, battery, your own text. Up to 24 favourites can be chosen and sent with the knob, without a phone. As a keyboard, the knob is volume, scrolling or slides.
- **Light ring:** also breathing, comet, rainbow, or following the knob.
- **Battery:** charge, voltage, current, time left, and switching off by itself.

## Install

You need one of the two devices, and a phone with Android 8.0 or newer and Bluetooth 4.2. The AtomS3 also needs a USB-C port that powers it.

1. [Set up the device](#set-up-the-device). This is needed once.
2. Download `EspUtils-<version>.apk` from the [latest release](https://github.com/jakld/esp-utils/releases/latest) and open it on the phone.
3. Plug the AtomS3 in anywhere nearby, or switch the T-Embed on. Open the app, allow it to find Bluetooth devices, and swipe to your device.
4. Press the button on the AtomS3 or the knob of the T-Embed when the app asks for it, and confirm the pairing.

**Coming from version 1?** App and firmware 2 only work with each other. Install the new firmware the same way as the first time.

## Who can control it

The devices can type on your computer, so they only listen to paired phones over an encrypted connection. Pairing needs someone at the device:

- **First phone:** press the button or the knob. Pairing is open for 60 seconds, the light pulses blue.
- **Another phone:** hold the button while plugging in. On the T-Embed, hold the side key and choose it in the menu. Up to three phones are remembered.
- **Forget all phones:** hold the button for 10 seconds while plugging in, until the light flashes white. On the T-Embed it is in the same menu.

If the phone goes out of range, all keys are released. Whoever pairs within the 60 seconds has access, so watch that it is your phone.

The app also checks the device: it remembers its key and only sends to a device that proves to have it. After writing the firmware file again, the device has a new key. The app then asks whether it is yours.

Up to Android 11, the system only lets apps search for Bluetooth devices with location access. EspUtils does not use your location.

## Set up the device

This replaces the firmware on the device. Connect it to a computer and use one of these ways:

**With the finished file.** Download `EspUtils-firmware-<device>-<version>.bin` for your device (`atoms3-lite` or `t-embed-cc1101`) from the [latest release](https://github.com/jakld/esp-utils/releases/latest) and write it to address `0x0` with [esptool](https://docs.espressif.com/projects/esptool/en/latest/esp32s3/):

```bash
pip install esptool
esptool --chip esp32s3 write-flash 0x0 EspUtils-firmware-<device>-<version>.bin
```

**From the source code**, with [PlatformIO](https://platformio.org). The toolchain is downloaded into `firmware/.pio-core`, so other projects are not affected.

```bash
cd firmware && pio run -e atoms3-lite -t upload     # or -e t-embed-cc1101
```

If the device does not show up, turn off keyboard and mouse in the app or replug it. If that does not help, hold the reset button of the AtomS3 for about 2 seconds until the green light comes on, then try again. On the T-Embed, hold the knob while pressing reset.

## Build the app

```bash
./gradlew :app:installDebug
```

`./gradlew assembleRelease` builds the small release version. It is unsigned unless a `keystore.properties` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`) is in the project folder.

## Release a version

Add a section to `CHANGELOG.md` and push a tag such as `v1.2.3`. GitHub Actions then runs the tests and publishes the signed APK and the firmware files. The signing key comes from four repository secrets, listed at the top of `.github/workflows/build.yml`. The firmware has its own version, `FW_VERSION` in `firmware/platformio.ini`.

## How it is built

| Folder | Content |
| --- | --- |
| `firmware/` | PlatformIO, Arduino. Sends pulse timings, key codes and mouse movement. It knows no remotes and no keyboard layouts, so new ones never need a new firmware. |
| `hid/` | Plain Kotlin: key codes, keyboard layouts, text to key presses. |
| `ir/` | Plain Kotlin: protocol encoders, decoder for recordings, `.ir` files. |
| `app/` | The app. `device/` is the Bluetooth connection, `feature/` has one package per feature, `ui/stage/` draws the devices, the send button and the waves. |
| `tools/models/` | Builds the 3D models in Blender and bakes their light. |
| `tools/` | Database converter, hardware tests, emulator scripts. |
| `docs/PROTOCOL.md` | The Bluetooth protocol. |

**Adding a feature:** implement `Feature` in its own package below `app/.../feature/` and add it to the `features` list in `Feature.kt`. In the firmware, handle the new messages in `main.cpp` and add the capability to `caps`. The start screen picks it up from there.

## Tests

```bash
./gradlew test lint
```

The firmware is tested on the real device, plugged into a Linux computer with Bluetooth (needs `python3-dbus`, `python3-serial` and `python3-cryptography`, and access to `/dev/input`). Flash the `dry-run` environment first: its IR LED stays dark, and the test may open pairing over USB. The input of the device is caught, so nothing is typed on the desktop. For the T-Embed, flash `t-embed-dry-run`, set `KIND=t-embed`, and run `tools/test_t_embed.py` as well:

```bash
cd firmware && pio run -e dry-run -t upload && cd .. && python3 tools/test_firmware.py
```

An emulator has no Bluetooth. `tools/emulator.sh` starts one (it needs an AVD named `EspUtils_API_36`), and this lends the debug app the Bluetooth of the computer (`KIND=t-embed` for the T-Embed, both can run at once):

```bash
python3 tools/emulator_bridge.py
```

To build the 3D models again (needs Blender and the tools of Filament 1.77.2):

```bash
blender -b --factory-startup -P tools/models/bake.py -- t_embed
FILAMENT=/path/to/filament python3 tools/models/assets.py
```

To update the code database:

```bash
./gradlew :tools:irdb:run --args="/path/to/Flipper-IRDB $PWD/app/src/main/assets/irdb"
```

## Credits

- IR codes: [Flipper-IRDB](https://github.com/Lucaslhm/Flipper-IRDB) (CC0), commit 677dcea
- Fonts: [Space Grotesk](https://github.com/floriankarsten/space-grotesk) and [Inter](https://github.com/rsms/inter) (OFL)
- App: [Filament](https://github.com/google/filament), AndroidX, Jetpack Compose and Kotlin (Apache 2.0)
- Firmware: [ArduinoJson](https://github.com/bblanchon/ArduinoJson) (MIT), [LovyanGFX](https://github.com/lovyan03/LovyanGFX) (FreeBSD), [Arduino core for the ESP32](https://github.com/espressif/arduino-esp32) (LGPL 2.1), ESP-IDF and NimBLE (Apache 2.0), TinyUSB (MIT)

The licence texts are in `app/src/main/assets/licenses/`, which the app shows under About, and in `firmware/licenses/`.

## License

[GPL-3.0](LICENSE). The IR codes in `app/src/main/assets/irdb/` stay CC0.

EspUtils is not affiliated with M5Stack, LilyGO or any of the brands in the database.
