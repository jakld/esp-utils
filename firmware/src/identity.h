#pragma once

#include <ArduinoJson.h>

// Lets the app check that it talks to the same device as before. Anyone can copy the address and the name, but not the
// private key, which is made on the device and never leaves it.
namespace identity {
// Signs the `nonce` of a request. Returns an error code or null.
const char *prove(JsonObjectConst in, JsonObject out);
}  // namespace identity
