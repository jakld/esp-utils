#pragma once
#ifdef BOARD_T_EMBED
#include <ArduinoJson.h>
#include <FS.h>

// The microSD card. Reads everywhere, writes and deletes only inside /EspUtils.
namespace storage {
constexpr const char *kHome = "/EspUtils";
bool mount();    // Also after the card was changed. Needs a bus::Guard for everything done with the files.
fs::FS &card();
String newFile(const char *prefix, const char *extension);
bool validPath(const char *path);
const char *handle(const String &type, int id, JsonObjectConst in, bool &replied);
}  // namespace storage
#endif
