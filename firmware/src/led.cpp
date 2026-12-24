#include "led.h"

#include <Arduino.h>
#include <Preferences.h>

#include <algorithm>
#include <array>
#include <atomic>

#include "board.h"
#ifdef BOARD_T_EMBED
#include "screen.h"
#endif

namespace led {
namespace {
enum Mode : uint8_t { kOn = 0, kDipOnSend = 1, kFlashOnSend = 2 };
constexpr const char *kModeNames[] = {"on", "dip", "flash"};
constexpr uint32_t kMinSignalMs = 140;   // A single frame is too short to notice.
constexpr uint32_t kConfirmMs = 700;
constexpr uint32_t kSaveDelayMs = 1500;  // Colour sliders send many updates, flash should see one.

#ifdef QUIET
constexpr uint8_t kFirstBrightness = 14;
#else
constexpr uint8_t kFirstBrightness = 90;
#endif

struct Config {
  uint8_t mode = kOn, r = 0x2B, g = 0xE8, b = 0xC8, brightness = kFirstBrightness;
};
Config config;
std::atomic<bool> sending{false};
std::atomic<uint32_t> signalStart{0};
bool dirty = false;
uint32_t changedAt = 0;
int32_t shown = -1;
uint32_t confirmedAt = 0;
#ifdef BOARD_T_EMBED
#ifdef QUIET
constexpr uint32_t kPairing = 0x000008;
#else
constexpr uint32_t kPairing = 0x00083A;
#endif
enum Effect : uint8_t { kSolid, kBreathe, kComet, kRainbow, kKnob };
constexpr const char *kEffectNames[] = {"solid", "breathe", "comet", "rainbow", "knob"};
uint8_t effect = kSolid;
float position = 0;
bool pushed = false;
std::atomic<bool> alert{false}, alertVisible{false};
#endif

uint8_t scale(uint8_t channel) {
  // Gamma 2.2 so that brightness steps look even and colours match the screen.
  const float v = powf(channel / 255.0f, 2.2f) * powf(config.brightness / 255.0f, 2.2f) * 255.0f;
  return (channel && config.brightness && v < 1.0f) ? 1 : static_cast<uint8_t>(lroundf(v));
}

void save() {
  Preferences prefs;
  if (prefs.begin("led", false)) {
    prefs.putBytes("cfg", &config, sizeof(config));
    prefs.end();
  }
#ifdef BOARD_T_EMBED
  if (prefs.begin("ring", false)) {
    prefs.putUChar("fx", effect);
    prefs.end();
  }
#endif
  dirty = false;
}

#ifdef BOARD_T_EMBED
// Eight LEDs under the edge of the knob. An effect gives each a share of the colour from 0 to 1.
using Ring = std::array<uint32_t, board::kLedCount>;

void show(const Ring &colors) {
  static Ring last;
  static bool started = false;
  if (started && colors == last) return;
  if (!started) started = rmtInit(board::kLed, RMT_TX_MODE, RMT_MEM_NUM_BLOCKS_1, 10000000);
  rmt_data_t bits[board::kLedCount * 24];
  int n = 0;
  for (uint32_t rgb : colors) {
    const uint32_t grb = (rgb >> 8 & 0xFF) << 16 | (rgb >> 16 & 0xFF) << 8 | (rgb & 0xFF);
    for (int bit = 23; bit >= 0; bit--) {
      const bool one = grb >> bit & 1;
      bits[n].level0 = 1;
      bits[n].duration0 = one ? 8 : 4;
      bits[n].level1 = 0;
      bits[n++].duration1 = one ? 4 : 8;
    }
  }
  rmtWrite(board::kLed, bits, n, 20);
  last = colors;
}

uint32_t shade(uint32_t rgb, float share) {
  share = std::clamp(share, 0.0f, 1.0f);
  uint32_t out = 0;
  for (int shift = 0; shift < 24; shift += 8) out |= static_cast<uint32_t>(lroundf((rgb >> shift & 0xFF) * share)) << shift;
  return out;
}

uint32_t rainbow(float turn) {
  const float x = (turn - floorf(turn)) * 3;
  auto part = [&](float at) { return std::max(0.0f, 1 - std::min(fabsf(x - at), 3 - fabsf(x - at))); };
  return scale(255 * part(0)) << 16 | scale(255 * part(1)) << 8 | scale(255 * part(2));
}

float distance(float a, float b) {
  const float d = fabsf(a - b);
  return std::min(d, board::kLedCount - d);
}

Ring ringFor(uint32_t color, uint32_t now, bool signal) {
  Ring out{};
  const float seconds = now / 1000.0f;
  if (config.mode != kOn && signal) {
    // The signal runs once around instead of only switching.
    const float head = fmodf((now - signalStart) / 45.0f, board::kLedCount);
    for (int i = 0; i < board::kLedCount; i++) out[i] = shade(color, 1 - distance(i, head) / 2.5f);
    return out;
  }
  for (int i = 0; i < board::kLedCount; i++) {
    switch (effect) {
      case kBreathe: {
        const float wave = 0.5f - 0.5f * cosf(seconds * TWO_PI / 4);
        out[i] = shade(color, 0.08f + 0.92f * wave * wave);
        break;
      }
      case kComet: {
        const float behind = fmodf(seconds * 6 - i + 4096 * board::kLedCount, board::kLedCount);
        out[i] = shade(color, powf(1 - behind / board::kLedCount, 2.5f));
        break;
      }
      case kRainbow: out[i] = rainbow(seconds / 6 + static_cast<float>(i) / board::kLedCount); break;
      case kKnob: out[i] = shade(color, pushed ? 1 : 1 - distance(i, position) / 1.8f); break;
      default: out[i] = color;
    }
  }
  return out;
}
#endif
}  // namespace

void begin() {
#ifdef BOARD_T_EMBED
  Preferences ring;
  if (ring.begin("ring", true)) {
    effect = std::min<uint8_t>(ring.getUChar("fx", kSolid), kKnob);
    ring.end();
  }
#endif
  Preferences prefs;
  if (prefs.begin("led", true)) {
    Config stored;
    if (prefs.getBytes("cfg", &stored, sizeof(stored)) == sizeof(stored) && stored.mode <= kFlashOnSend) config = stored;
    prefs.end();
  }
}

void setSending(bool value) {
  if (value) signalStart = millis();
  sending = value;
}

void poll(bool pairing) {
  const uint32_t now = millis();
  const bool signal = sending || (signalStart != 0 && now - signalStart < kMinSignalMs);
  const bool lit = config.mode == kOn || (config.mode == kDipOnSend) != signal;
  int32_t want = lit ? (scale(config.r) << 16 | scale(config.g) << 8 | scale(config.b)) : 0;
  if (pairing) {
    const float wave = 0.5f - 0.5f * cosf(now % 1200 / 1200.0f * TWO_PI);
    want = static_cast<int32_t>(2 + 70 * wave * wave);
  }
  if (confirmedAt != 0 && now - confirmedAt < kConfirmMs) want = 0x505050;
#ifdef BOARD_T_EMBED
  static uint32_t frameAt = 0;
  if (now - frameAt >= 16) {
    frameAt = now;
    Ring ring;
    const bool confirming = confirmedAt != 0 && now - confirmedAt < kConfirmMs;
    if (alert) {
      const float turn = now / 200.0f;
      for (int i = 0; i < board::kLedCount; i++) ring[i] = shade(0x300000, 0.3f + 0.7f * (0.5f + 0.5f * sinf(turn + i * TWO_PI / board::kLedCount)));
    } else if (pairing) {
      const float head = fmodf(now / 110.0f, board::kLedCount);
      for (int i = 0; i < board::kLedCount; i++) ring[i] = shade(kPairing, 1 - distance(i, head) / 3);
    } else if (confirming || !want) {
      ring.fill(want);
    } else {
      ring = ringFor(want, now, signal);
    }
    show(ring);
    alertVisible = alert.load();
  }
  if (want != shown) {
    screen::setAccent(config.r, config.g, config.b);
    shown = want;
  }
#else
  if (want != shown) {
    rgbLedWrite(board::kLed, want >> 16 & 0xFF, want >> 8 & 0xFF, want & 0xFF);
    shown = want;
  }
#endif
  // Not while sending: writing flash holds up the interrupt that feeds the IR LED.
  if (dirty && !sending && now - changedAt > kSaveDelayMs) save();
}

void confirm() { confirmedAt = millis(); }

void flush() {
  if (dirty) save();
}

void describe(JsonObject out) {
  char color[7];
  snprintf(color, sizeof(color), "%02X%02X%02X", config.r, config.g, config.b);
  out["mode"] = kModeNames[config.mode];
  out["color"] = color;
  out["bri"] = config.brightness;
#ifdef BOARD_T_EMBED
  out["fx"] = kEffectNames[effect];
#endif
}

const char *apply(JsonObjectConst in) {
  Config next = config;
  if (!in["mode"].isNull()) {
    const char *name = in["mode"] | "";
    int found = -1;
    for (int i = 0; i < 3; i++)
      if (!strcmp(name, kModeNames[i])) found = i;
    if (found < 0) return "bad_mode";
    next.mode = found;
  }
  if (!in["color"].isNull()) {
    const char *hex = in["color"] | "";
    if (strlen(hex) != 6 || strspn(hex, "0123456789abcdefABCDEF") != 6) return "bad_color";
    const uint32_t v = strtoul(hex, nullptr, 16);
    next.r = v >> 16;
    next.g = v >> 8;
    next.b = v;
  }
  if (!in["bri"].isNull()) {
    const int v = in["bri"] | -1;
    if (v < 0 || v > 255) return "bad_brightness";
    next.brightness = v;
  }
#ifdef BOARD_T_EMBED
  if (!in["fx"].isNull()) {
    const char *name = in["fx"] | "";
    const auto found = std::find_if(std::begin(kEffectNames), std::end(kEffectNames), [&](const char *n) { return !strcmp(n, name); });
    if (found == std::end(kEffectNames)) return "bad_effect";
    effect = found - std::begin(kEffectNames);
  }
#endif
  config = next;
  dirty = true;
  changedAt = millis();
  return nullptr;
}

#ifdef BOARD_T_EMBED
void turned(int steps) {
  position = fmodf(position + steps + 1000 * board::kLedCount, board::kLedCount);
}
void pressed(bool down) { pushed = down; }
void setAlert(bool on) {
  alertVisible = false;
  alert = on;
}
bool alertShown() { return alertVisible; }
#endif
}  // namespace led
