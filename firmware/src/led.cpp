#include "led.h"

#include <Arduino.h>
#include <Preferences.h>

#include <atomic>

#include "board.h"

namespace led {
namespace {
enum Mode : uint8_t { kOn = 0, kDipOnSend = 1, kFlashOnSend = 2 };
constexpr const char *kModeNames[] = {"on", "dip", "flash"};
constexpr uint32_t kMinSignalMs = 140;   // A single frame is too short to notice.
constexpr uint32_t kConfirmMs = 700;
constexpr uint32_t kSaveDelayMs = 1500;  // Colour sliders send many updates, flash should see one.

struct Config {
  uint8_t mode = kOn, r = 0x2B, g = 0xE8, b = 0xC8, brightness = 90;
};
Config config;
std::atomic<bool> sending{false};
std::atomic<uint32_t> signalStart{0};
bool dirty = false;
uint32_t changedAt = 0;
int32_t shown = -1;
uint32_t confirmedAt = 0;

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
  dirty = false;
}
}  // namespace

void begin() {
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
  if (want != shown) {
    rgbLedWrite(board::kLed, want >> 16 & 0xFF, want >> 8 & 0xFF, want & 0xFF);
    shown = want;
  }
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
  config = next;
  dirty = true;
  changedAt = millis();
  return nullptr;
}
}  // namespace led
