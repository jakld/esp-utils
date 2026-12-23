#include "knob.h"
#ifdef BOARD_T_EMBED
#include <Arduino.h>

#include <atomic>

#include "board.h"

namespace knob {
namespace {
constexpr uint32_t kDebounceMs = 15;
constexpr uint32_t kLongMs = 700;
std::atomic<int> quarters{0};
volatile uint8_t phase = 0;

void IRAM_ATTR onTurn() {
  // Only valid transitions count, contact bounce goes back and forth and adds up to nothing.
  static const DRAM_ATTR int8_t kStep[16] = {0, -1, 1, 0, 1, 0, 0, -1, -1, 0, 0, 1, 0, 1, -1, 0};
  const uint8_t now = gpio_get_level(board::kKnobA) << 1 | gpio_get_level(board::kKnobB);
  quarters += kStep[phase << 2 | now];
  phase = now;
}
}  // namespace

void begin() {
  pinMode(board::kKnobA, INPUT_PULLUP);
  pinMode(board::kKnobB, INPUT_PULLUP);
  pinMode(board::kSideKey, INPUT_PULLUP);
  phase = digitalRead(board::kKnobA) << 1 | digitalRead(board::kKnobB);
  attachInterrupt(board::kKnobA, onTurn, CHANGE);
  attachInterrupt(board::kKnobB, onTurn, CHANGE);
}

int takeSteps() {
  // Two transitions per click.
  const int steps = quarters / 2;
  if (steps) quarters -= steps * 2;
  return steps;
}

Key takeKey() {
  static bool stable = false, last = false, reported = true;  // Held since the start (woken up by it): not a press.
  static uint32_t changedAt = 0;
  const bool raw = digitalRead(board::kSideKey) == LOW;
  const uint32_t now = millis();
  if (raw != last) {
    last = raw;
    changedAt = now;
  }
  if (raw != stable && now - changedAt >= kDebounceMs) {
    stable = raw;
    if (!stable && !reported) {
      reported = true;
      return Key::kShort;
    }
    if (stable) reported = now < 1500;
  }
  if (stable && !reported && now - changedAt > kLongMs) {
    reported = true;
    return Key::kLong;
  }
  return Key::kNone;
}
}  // namespace knob
#endif
