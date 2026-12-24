# Changelog

## 2.3.0

- AtomS3 Lite: the spectrum now opens and shows the Wi-Fi networks nearby with channel and strength. The other bands need radio chips that it does not have, they are greyed out

### Update

Install the new app over the old one, and flash `EspUtils-firmware-atoms3-lite-2.3.0.bin` to the AtomS3. This erases its settings and pairings, so remove “EspUtils” in the phone's Bluetooth settings and pair again. For the T-Embed nothing has changed, its firmware can stay.

## 2.2.0

- Both devices show the same tiles. What a device does not have is greyed out
- T-Embed: the knob now switches between the signal from the app and the favourites. Before, the signal from the app hid the favourites. The display also says which remote a button is from
- NFC:
  - Writes to MIFARE Classic 1K cards that are blank or hold links and texts. Many phones cannot read this kind of card
  - Prepares blank NTAG and Ultralight tags for content
  - Says why a tag could not be written, and shows tags that are protected by a password as such
  - The app now says where the antenna is: on the side with the memory card

### Update

Install the new app over the old one, and flash `EspUtils-firmware-t-embed-cc1101-2.2.0.bin` to the T-Embed. This erases its settings and pairings, so remove “EspUtils” in the phone's Bluetooth settings and pair again. For the AtomS3 nothing has changed, its firmware can stay.

## 2.1.0

A second device: the LilyGO T-Embed CC1101 Plus. Swipe the model on the start screen to switch between the two, both can be connected at once.

- T-Embed CC1101 Plus, with its own firmware:
  - Infrared, light, keyboard and mouse as on the AtomS3, learning without an extra receiver
  - Radio remotes at 433 and 868 MHz: record, save, send, import `.sub` files
  - NFC: read tags, write links, texts and Wi-Fi access to your own, act as a tag
  - Spectrum of 2.4 GHz, 433 and 868 MHz, and Wi-Fi networks nearby
  - Sound level, recording to the memory card, tones, WAV files, find the device
  - Files on the memory card
  - Display with clock and your own text, favourites on the knob, battery
- Both devices are now shown as detailed 3D models, on every Android version. The T-Embed glows from the inside, its display shows what the real one shows
- Effects for the light ring
- The app recognises your device by a key, so nobody nearby can imitate it to read what you type
- About page with version and licences

### Update

Install the new app over the old one. Remotes and texts stay. An AtomS3 with firmware 2.0.0 keeps working. Update it as well, so that the app can check that it is really yours: flash `EspUtils-firmware-atoms3-lite-2.1.0.bin`. This erases its settings and pairings, so remove “EspUtils” in the phone's Bluetooth settings and pair again.

For the T-Embed, flash `EspUtils-firmware-t-embed-cc1101-2.1.0.bin`. This replaces the firmware on it, for example Bruce. The [README](https://github.com/jakld/esp-utils#set-up-the-device) shows how.

### Good to know

- Radio only sends where the EU allows it without a licence. Changing codes, as used by cars and garages, are recognised but not sent.
- The app is larger because of the 3D engine.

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
