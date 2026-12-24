#pragma once
#ifdef BOARD_T_EMBED
#include <ArduinoJson.h>

// NFC with the PN532. Reads what tags give to everyone, writes links and texts to unprotected tags, and can act as
// such a tag itself. Of keys it only knows the published ones for blank and for open cards, and it copies no cards.
namespace nfc {
void begin();
bool present();
const char *scan(JsonObjectConst in);     // Reports every tag until stopped.
const char *write(JsonObjectConst in);    // {ndef}: to the next tag.
const char *emulate(JsonObjectConst in);  // {ndef}: is a tag with this content.
#ifdef DEV_SERIAL
const char *raw(JsonObjectConst in, JsonObject reply);  // {ndef}: one command for the chip itself.
#endif
void stop();
}  // namespace nfc
#endif
