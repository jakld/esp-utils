#pragma once
#ifdef BOARD_T_EMBED
#include <ArduinoJson.h>

// What the knob chooses from and its press sends: the signal selected in the app, then the favourites. The app fills
// the favourites, they stay in flash and work without a phone.
namespace favourites {
void begin();
bool empty();
void turn(int steps);
bool onApp();  // The signal from the app is the chosen one. Then press() is not for here, main.cpp has the signal.
void setApp(const char *name, const char *from, uint32_t tag);  // Without a name there is none.
void press(bool down);
void describe(JsonObject out);  // For tests.
uint32_t revision();  // Chosen by the app, so it knows whether the list is still its own.
const char *clear();
const char *add(JsonObjectConst in);
const char *save(JsonObjectConst in);
}  // namespace favourites
#endif
