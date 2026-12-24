#pragma once
#ifdef BOARD_T_EMBED
#include <ArduinoJson.h>

#include <memory>
#include <vector>

// Simple radio remotes (on-off keying) with the CC1101. Receives anywhere the chip can, sends only in the two
// European bands for remotes, briefly, and never codes that change with every press.
struct SubSignal {
  uint32_t hz = 433920000;
  uint32_t tag = 0;
  uint8_t repeat = 5;            // Frames per press.
  std::vector<uint32_t> timings;  // µs, starts with a mark, alternating, ends with the gap.

  static std::shared_ptr<SubSignal> parse(JsonObjectConst in, const char *&error);
};

namespace subghz {
enum class Source : uint8_t { kApp, kButton };

void begin();
bool present();
const char *press(std::shared_ptr<const SubSignal> signal, Source source, bool hold);
void release(Source source);
void abortApp();  // Also what the app has already ordered.
void keepAlive();
const char *listen(JsonObjectConst in);
const char *scan(JsonObjectConst in);
const char *configure(JsonObjectConst in);
void stop();  // Ends listening and scanning, not sending.
void describe(JsonObject out);
bool looksRolling(const std::vector<uint32_t> &timings);
}  // namespace subghz
#endif
