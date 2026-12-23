# Changelog

## 1.0.0

First release. EspUtils turns an M5Stack AtomS3 Lite on the phone's USB-C port into a universal infrared remote.

- Send button around the USB-C port: press to send, hold to repeat. The button on the AtomS3 sends the same signal.
- 976 remotes for TVs, audio, projectors and LED lights, all offline
- Code search, learning from an existing remote, import and sharing of `.ir` files
- LED colour, brightness and three modes
- English and German, no internet permission

### Install

1. Flash `EspUtils-firmware-1.0.0.bin` to the AtomS3 Lite, once. This replaces the firmware on the device. The [README](https://github.com/jakld/esp-utils#set-up-the-atoms3) shows how.
2. Install `EspUtils-1.0.0.apk` on the phone. Android 8.0 or newer.
3. Plug the AtomS3 into the phone.

### Good to know

- The AtomS3 Lite can only send. Learning needs an IR receiver on the Grove port, for example the M5Stack Unit IR (U002). It has only been tested with a simulated receiver so far.
