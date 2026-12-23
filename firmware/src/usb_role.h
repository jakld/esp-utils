#pragma once

// The chip has one USB port for two roles: serial port (for flashing) or keyboard and mouse.
// Changing the role restarts the chip. Input is forgotten without power, so it is always off after plugging in.
namespace usb_role {
void begin();  // Early in setup().
bool isInput();
[[noreturn]] void restartAs(bool input);
}  // namespace usb_role
