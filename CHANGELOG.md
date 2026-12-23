# Changelog

## 2.0.0

The AtomS3 is now controlled over Bluetooth and can be plugged in anywhere. New: it can be the keyboard and mouse of the computer it is plugged into.

- Keyboard and mouse: touchpad with scrolling, dragging and right click, live typing (German and US layout), special keys, slide control, media keys, saved texts
- The mode is off after plugging in and has to be turned on in the app
- Bluetooth instead of the USB cable. The phone can still power the AtomS3
- Only paired phones get through. Pairing needs the button on the AtomS3
- Infrared and light work as before

### Update

App and firmware 2 only work with each other, so both are needed:

1. Flash `EspUtils-firmware-2.0.0.bin` to the AtomS3 Lite. The [README](https://github.com/jakld/esp-utils#set-up-the-atoms3) shows how. Your light settings go back to the default.
2. Install `EspUtils-2.0.0.apk` over the old app. Your remotes stay.
3. Plug the AtomS3 in, open the app and press the button on the AtomS3 when asked.

### Good to know

- Keyboard and mouse were tested on Linux. Other systems should work, since it is a standard USB device.
- Turn the mode off or replug the AtomS3 before flashing it.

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
