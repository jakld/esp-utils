#pragma once
#ifdef BOARD_T_EMBED
#include <ArduinoJson.h>

// What the knob offers without a phone. The app fills the list, it stays in flash.
namespace favourites {
void begin();
bool empty();
void turn(int steps);
void press(bool down);
uint32_t revision();  // Chosen by the app, so it knows whether the list is still its own.
const char *clear();
const char *add(JsonObjectConst in);
const char *save(JsonObjectConst in);
}  // namespace favourites
#endif
