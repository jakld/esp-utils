#pragma once
#include <ArduinoJson.h>

// Everything the T-Embed has on top of the AtomS3 Lite. On the AtomS3 Lite nothing of it exists.
namespace extras {
#ifdef BOARD_T_EMBED
void begin();
void poll();
bool onButton(bool down, bool armed);  // True: handled, the press means something else than sending the armed signal.
void onConnection(bool connected);
void beforeRestart();  // Closes open files.
void setArmed(const char *name, const char *from = "", uint32_t tag = 0);  // Without a name nothing is armed.
void describe(JsonObject info);  // Adds capabilities and states.
bool handle(const char *type, int id, JsonDocument &doc, const char *&error, bool &replied);  // False: unknown message.
#else
inline void begin() {}
inline void poll() {}
inline bool onButton(bool, bool) { return false; }
inline void onConnection(bool) {}
inline void beforeRestart() {}
inline void setArmed(const char *, const char * = "", uint32_t = 0) {}
inline void describe(JsonObject) {}
inline bool handle(const char *, int, JsonDocument &, const char *&, bool &) { return false; }
#endif
}  // namespace extras
