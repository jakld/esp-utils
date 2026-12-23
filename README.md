# EspUtils

An Android app for an [M5Stack AtomS3 Lite](https://docs.m5stack.com/en/core/AtomS3%20Lite). It turns the AtomS3 into a universal infrared remote, and into a wireless keyboard and mouse for any computer you plug it into.

No internet permission, no account. The app talks to the device over Bluetooth, so it can be plugged in anywhere: a computer, a TV, a charger, or the phone itself.

<p>
  <img src="docs/images/home.png" width="32%" alt="Start screen with the connected device">
  <img src="docs/images/touchpad.png" width="32%" alt="Touchpad with a light trail">
  <img src="docs/images/keyboard.png" width="32%" alt="Keyboard with the keys a phone does not have">
</p>
<p>
  <img src="docs/images/remote.png" width="32%" alt="A TV remote">
  <img src="docs/images/send.png" width="32%" alt="Sending a signal">
  <img src="docs/images/light.png" width="32%" alt="LED settings">
</p>

## Features

- **Keyboard and mouse:** the AtomS3 becomes a USB input device for whatever it is plugged into, without software on that computer. Touchpad, live typing with German or US layout, slide control, media keys and saved texts. It is off after plugging in, until you turn it on in the app.
- **Send button for infrared.** Press to send, hold to repeat. The button on the AtomS3 sends the same signal.
- **Remotes**, from four sources:
  - **Database:** 976 remotes for TVs, audio, projectors and LED lights, all offline.
  - **Code search:** tries the codes of a brand one by one until your device reacts.
  - **Learn:** records your own remote. The AtomS3 Lite can only send, so this needs an IR receiver on the Grove port, for example the M5Stack Unit IR (U002).
  - **Import** of `.ir` files in the Flipper Zero format. Remotes can be shared in the same format.
- **Light:** colour, brightness, and one of three modes: always on, off while sending, on while sending. The app takes on the colour of the LED.
- Protocols: NEC (also extended and 42 bit), Samsung32, RC5, RC5X, RC6, SIRC 12/15/20, Kaseikyo, RCA, Pioneer, and raw timings.
- English and German. Android 8.0 or newer; the 3D model and the wave distortion need Android 13, older versions get a simpler drawing.

## Install

You need an AtomS3 Lite, a phone with Android 8.0 or newer and Bluetooth 4.2, and a USB-C port that powers the AtomS3.

1. [Set up the AtomS3](#set-up-the-atoms3). This is needed once.
2. Download `EspUtils-<version>.apk` from the [latest release](https://github.com/jakld/esp-utils/releases/latest) and open it on the phone.
3. Plug the AtomS3 in anywhere nearby, open the app and allow it to find Bluetooth devices.
4. Press the button on the AtomS3 when the app asks for it, and confirm the pairing.

**Coming from version 1?** App and firmware 2 only work with each other. Install the new firmware the same way as the first time.

## Who can control it

The AtomS3 can type on your computer, so it only listens to paired phones over an encrypted connection. Pairing needs someone at the device:

- **First phone:** press the button. Pairing is open for 60 seconds, the light pulses blue.
- **Another phone:** hold the button while plugging in. Up to three phones are remembered.
- **Forget all phones:** hold the button for 10 seconds while plugging in, until the light flashes white.

If the phone goes out of range, all keys are released. Whoever pairs within the 60 seconds has access, so watch that it is your phone.

Up to Android 11, the system only lets apps search for Bluetooth devices with location access. EspUtils does not use your location.

## Set up the AtomS3

This replaces the firmware on the device. Connect it to a computer and use one of these ways:

**With the finished file.** Download `EspUtils-firmware-<version>.bin` from the [latest release](https://github.com/jakld/esp-utils/releases/latest) and write it to address `0x0` with [esptool](https://docs.espressif.com/projects/esptool/en/latest/esp32s3/):

```bash
pip install esptool
esptool --chip esp32s3 write-flash 0x0 EspUtils-firmware-<version>.bin
```

**From the source code**, with [PlatformIO](https://platformio.org). The toolchain is downloaded into `firmware/.pio-core`, so other projects are not affected.

```bash
cd firmware && pio run -t upload
```

If the device does not show up, turn off keyboard and mouse in the app or replug it. If that does not help, hold its reset button for about 2 seconds until the green light comes on, then try again.

## Build the app

```bash
./gradlew :app:installDebug
```

`./gradlew assembleRelease` builds the small release version. It is unsigned unless a `keystore.properties` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`) is in the project folder.

## Release a version

Add a section to `CHANGELOG.md` and push a tag such as `v1.2.3`. GitHub Actions then runs the tests and publishes the signed APK and the firmware file. The signing key comes from four repository secrets, listed at the top of `.github/workflows/build.yml`. The firmware has its own version, `FW_VERSION` in `firmware/platformio.ini`.

## How it is built

| Folder | Content |
| --- | --- |
| `firmware/` | PlatformIO, Arduino. Sends pulse timings, key codes and mouse movement. It knows no remotes and no keyboard layouts, so new ones never need a new firmware. |
| `hid/` | Plain Kotlin: key codes, keyboard layouts, text to key presses. |
| `ir/` | Plain Kotlin: protocol encoders, decoder for recordings, `.ir` files. |
| `app/` | The app. `device/` is the Bluetooth connection, `feature/` has one package per feature, `ui/stage/` draws the device, the send button and the waves. |
| `tools/` | Database converter, hardware test, emulator scripts. |
| `docs/PROTOCOL.md` | The Bluetooth protocol. |

**Adding a feature:** implement `Feature` in its own package below `app/.../feature/` and add it to the `features` list in `Feature.kt`. In the firmware, handle the new messages in `main.cpp` and add the capability to `caps`. The start screen picks it up from there.

## Tests

```bash
./gradlew test lint
```

The firmware is tested on the real device, plugged into a Linux computer with Bluetooth (needs `python3-dbus` and `python3-serial`, and access to `/dev/input`). Flash the `dry-run` environment first: its IR LED stays dark, and the test may open pairing over USB. The input of the device is caught, so nothing is typed on the desktop:

```bash
cd firmware && pio run -e dry-run -t upload && cd .. && python3 tools/test_firmware.py
```

An emulator has no Bluetooth. `tools/emulator.sh` starts one (it needs an AVD named `EspUtils_API_36`), and this lends the debug app the Bluetooth of the computer:

```bash
python3 tools/emulator_bridge.py
```

To update the code database:

```bash
./gradlew :tools:irdb:run --args="/path/to/Flipper-IRDB $PWD/app/src/main/assets/irdb"
```

## Credits

- IR codes: [Flipper-IRDB](https://github.com/Lucaslhm/Flipper-IRDB) (CC0), commit 677dcea
- Fonts: [Space Grotesk](https://github.com/floriankarsten/space-grotesk) and [Inter](https://github.com/rsms/inter) (OFL)
- App: AndroidX, Jetpack Compose and Kotlin (Apache 2.0)
- Firmware: [ArduinoJson](https://github.com/bblanchon/ArduinoJson) (MIT), [Arduino core for the ESP32](https://github.com/espressif/arduino-esp32) (LGPL 2.1), ESP-IDF and NimBLE (Apache 2.0), TinyUSB (MIT)

The licence texts of the fonts are in `app/src/main/assets/licenses/` and in the APK.

## License

[GPL-3.0](LICENSE). The IR codes in `app/src/main/assets/irdb/` stay CC0.

EspUtils is not affiliated with M5Stack or any of the brands in the database.
