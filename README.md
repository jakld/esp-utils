# EspUtils

An Android app for an [M5Stack AtomS3 Lite](https://docs.m5stack.com/en/core/AtomS3%20Lite) on the phone's USB-C port. Its first feature turns the AtomS3 into a universal infrared remote.

No internet permission, no account. The app talks to the device over USB only.

<p>
  <img src="docs/images/home.png" width="24%" alt="Start screen with the connected device">
  <img src="docs/images/remote.png" width="24%" alt="A TV remote">
  <img src="docs/images/send.png" width="24%" alt="Sending a signal">
  <img src="docs/images/light.png" width="24%" alt="LED settings">
</p>

## Features

- **Send button around the USB-C port.** Press to send, hold to repeat. The button on the AtomS3 sends the same signal.
- **Remotes**, from four sources:
  - **Database:** 976 remotes for TVs, audio, projectors and LED lights, all offline.
  - **Code search:** tries the codes of a brand one by one until your device reacts.
  - **Learn:** records your own remote. The AtomS3 Lite can only send, so this needs an IR receiver on the Grove port, for example the M5Stack Unit IR (U002).
  - **Import** of `.ir` files in the Flipper Zero format. Remotes can be shared in the same format.
- **Light:** colour, brightness, and one of three modes: always on, off while sending, on while sending. The app takes on the colour of the LED.
- Protocols: NEC (also extended and 42 bit), Samsung32, RC5, RC5X, RC6, SIRC 12/15/20, Kaseikyo, RCA, Pioneer, and raw timings.
- English and German. Android 8.0 or newer; the 3D model and the wave distortion need Android 13, older versions get a simpler drawing.

## Install

You need an AtomS3 Lite, a phone with Android 8.0 or newer and USB host support, and a USB-C to USB-C cable or adapter.

1. [Set up the AtomS3](#set-up-the-atoms3). This is needed once.
2. Download `EspUtils-<version>.apk` from the [latest release](https://github.com/jakld/esp-utils/releases/latest) and open it on the phone.
3. Plug the AtomS3 into the phone and allow USB access.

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

If the device does not show up, hold its reset button for about 2 seconds until the green light comes on, then try again.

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
| `firmware/` | PlatformIO, Arduino. Sends pulse timings, knows no protocols, so new remotes never need a new firmware. |
| `ir/` | Plain Kotlin: protocol encoders, decoder for recordings, `.ir` files. |
| `app/` | The app. `device/` is the USB connection, `feature/` has one package per feature, `ui/stage/` draws the device, the send button and the waves. |
| `tools/` | Database converter, hardware test, emulator script. |
| `docs/PROTOCOL.md` | The USB protocol. |

**Adding a feature:** implement `Feature` in its own package below `app/.../feature/` and add it to the `features` list in `Feature.kt`. In the firmware, handle the new messages in `main.cpp` and add the capability to `caps`. The start screen picks it up from there.

## Tests

```bash
./gradlew test lint
```

The firmware is tested on the real device (needs `pyserial`). It only sends a made-up code:

```bash
python3 tools/test_firmware.py
```

`tools/emulator.sh` starts an emulator that uses the real AtomS3 from the computer's USB port. It needs an AVD named `EspUtils_API_36` with the "default" system image, and write access to the device:

```bash
echo 'SUBSYSTEM=="usb", ATTR{idVendor}=="303a", ATTR{idProduct}=="1001", MODE="0660", GROUP="plugdev", ENV{ID_MM_DEVICE_IGNORE}="1"' | sudo tee /etc/udev/rules.d/71-esp-utils.rules
```

Run `tools/usb_release.py` after closing the emulator to get the serial port back. To test with real codes without switching anything in the room, flash the `dry-run` environment (`pio run -e dry-run -t upload`): everything works, but the IR LED stays dark.

To update the code database:

```bash
./gradlew :tools:irdb:run --args="/path/to/Flipper-IRDB $PWD/app/src/main/assets/irdb"
```

## Credits

- IR codes: [Flipper-IRDB](https://github.com/Lucaslhm/Flipper-IRDB) (CC0), commit 677dcea
- USB: [usb-serial-for-android](https://github.com/mik3y/usb-serial-for-android) (MIT)
- Fonts: [Space Grotesk](https://github.com/floriankarsten/space-grotesk) and [Inter](https://github.com/rsms/inter) (OFL)
- App: AndroidX, Jetpack Compose and Kotlin (Apache 2.0)
- Firmware: [ArduinoJson](https://github.com/bblanchon/ArduinoJson) (MIT), [Arduino core for the ESP32](https://github.com/espressif/arduino-esp32) (LGPL 2.1), ESP-IDF (Apache 2.0)

The licence texts of the fonts and the USB library are in `app/src/main/assets/licenses/` and in the APK.

## License

[GPL-3.0](LICENSE). The IR codes in `app/src/main/assets/irdb/` stay CC0.

EspUtils is not affiliated with M5Stack or any of the brands in the database.
