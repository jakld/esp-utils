# Progress

Working notes for resuming the build. Plan: see README once finished.

- [x] Preflight: firmware backup (`backup/`, not in git), flashing, emulator with real ESP over USB (`tools/emulator.sh`)
- [x] Firmware, tested on the device with `tools/test_firmware.py`
- [x] `:ir` protocols + database (`tools/irdb`, Flipper-IRDB 677dcea, CC0)
- [ ] App core
- [ ] UI
- [ ] Review
- [ ] Final test, README, APK

Rules for testing: never send real remote codes over GPIO4 at night (use the loopback pin GPIO5), only the made-up NEC test code.
