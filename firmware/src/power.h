#pragma once
#ifdef BOARD_T_EMBED
#include <ArduinoJson.h>

// Battery, charger and sleep.
namespace power {
struct State {
  int percent = -1, millivolts = 0, milliamps = 0, minutes = -1;  // Negative current: discharging.
  bool usb = false, charging = false, full = false;
};
void begin();
void poll(bool connected);
void touched();  // Someone uses the device, the time until it sleeps starts again.
State state();   // Safe from any task.
bool takeChange();
void describe(JsonObject out);
const char *apply(JsonObjectConst in);
[[noreturn]] void sleep();  // Until the side key is pressed.
}  // namespace power
#endif
