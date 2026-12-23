#pragma once
#include <ArduinoJson.h>

// Keyboard, mouse and media keys on the USB port. Knows key codes only, layouts are the app's business.
// Main loop only. Works only while usb_role::isInput().
namespace hid {
void begin();
void end();         // Lets go of everything and leaves the bus.
void poll();
void releaseAll();  // Also ends typing.
void describe(JsonObject out);
bool takeChange();      // True once after something in describe() changed.
bool takeTypingDone();  // True once after all queued typing went out.

// Return an error code or nullptr.
const char *keys(JsonObjectConst in);
const char *mouse(JsonObjectConst in);
const char *media(JsonObjectConst in);
const char *type(JsonObjectConst in);
void keepAlive();
}  // namespace hid
