#pragma once
#include <ArduinoJson.h>

// Status LED. "Sending" is the signal: depending on the mode the LED goes dark or lights up for it.
namespace led {
void begin();
void poll();
void setSending(bool sending);  // Safe from any task.
void describe(JsonObject out);
const char *apply(JsonObjectConst in);  // Returns an error code or nullptr.
}  // namespace led
