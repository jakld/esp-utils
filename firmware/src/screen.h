#pragma once
#ifdef BOARD_T_EMBED
#include <Arduino.h>
#include <ArduinoJson.h>

#include <vector>

// The display. Setters are safe from any task and only leave a note, a task of its own draws.
namespace screen {
struct Entry {
  String name, from;  // The button and its remote.
  char kind;  // 'i' infrared, 's' radio.
};
// What the device is busy with. Shown instead of the normal page. The microphone has the first place:
// it is never covered, and while the menu is open the top line says so.
enum class Activity : uint8_t { kNone, kSubListen, kSubScan, kNfc, kNfcEmulate, kNrf, kWifi, kMic, kRecord, kSound };

void begin();
void off();
void setLink(bool connected, bool pairing);
void setInput(bool on, const char *knobMode);
void setChoices(std::vector<Entry> list, int selected);
void select(int index, int direction);
void touchChoice();  // Shows it for a moment, even if something else is going on.
void setSending(bool sending);
void setMenu(int index);  // -1: closed.
void setAccent(uint8_t r, uint8_t g, uint8_t b);
void setActivity(Activity activity, const char *detail = "");
void clearActivity(Activity activity);  // Only if it is still the one shown.
void setBars(Activity activity, const uint8_t *values, size_t n);  // 0–255 each, at most 160. Only if it is the one shown.
uint32_t frames();  // Pictures that reached the display.

void describe(JsonObject out);
const char *apply(JsonObjectConst in);
bool copyRows(int y, int rows, uint8_t *out);  // RGB565, big endian. For tests.
constexpr int kWidth = 320, kHeight = 170;
}  // namespace screen
#endif
