#pragma once
#include <ArduinoJson.h>

// Status LED. "Sending" is the signal: depending on the mode the LED goes dark or lights up for it.
namespace led {
void begin();
void poll(bool pairing);  // Pulses blue while pairing is open.
void confirm();            // One white flash.
void flush();              // Stores a pending change now.
void setSending(bool sending);  // Safe from any task.
void describe(JsonObject out);
const char *apply(JsonObjectConst in);  // Returns an error code or nullptr.

#ifdef BOARD_T_EMBED
// The ring around the knob.
void turned(int steps);
void pressed(bool down);
bool alertShown();
void setAlert(bool on);  // Red while the microphone runs. Cannot be switched off by the settings.
#endif
}  // namespace led
