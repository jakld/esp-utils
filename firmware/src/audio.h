#pragma once
#ifdef BOARD_T_EMBED
#include <ArduinoJson.h>

// Microphone and speaker. While the microphone runs, display and LED ring show it, always.
namespace audio {
void begin();
const char *microphone(JsonObjectConst in);  // {on, rec}
const char *play(const String &type, JsonObjectConst in);
void stopMicrophone();
void stopSound();
}  // namespace audio
#endif
