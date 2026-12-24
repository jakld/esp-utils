#include "power.h"
#ifdef BOARD_T_EMBED
#include <Arduino.h>
#include <Preferences.h>
#include <Wire.h>
#include <driver/rtc_io.h>
#include <esp_sleep.h>

#include "audio.h"
#include "board.h"
#include "bus.h"
#include "link.h"
#include "screen.h"

namespace power {
namespace {
constexpr uint8_t kCharger = 0x6B;  // BQ25896
constexpr uint8_t kGauge = 0x55;    // BQ27220
constexpr uint32_t kPollMs = 2000;

portMUX_TYPE mux = portMUX_INITIALIZER_UNLOCKED;
State current, sent;
bool changed = false;
int sleepMinutes = 10;  // 0: never. Only on battery and without a phone.
uint32_t touchedAt = 0;
RTC_DATA_ATTR bool sleptOnUsb = false;

bool readBytes(uint8_t address, uint8_t reg, uint8_t *out, size_t n) {
  bus::Wires guard;
  Wire.beginTransmission(address);
  Wire.write(reg);
  if (Wire.endTransmission(false) != 0 || Wire.requestFrom(address, n) != n) return false;
  for (size_t i = 0; i < n; i++) out[i] = Wire.read();
  return true;
}
int readByte(uint8_t address, uint8_t reg) {
  uint8_t v;
  return readBytes(address, reg, &v, 1) ? v : -1;
}
bool readWord(uint8_t reg, int &out) {
  uint8_t v[2];
  if (!readBytes(kGauge, reg, v, 2)) return false;
  out = v[0] | v[1] << 8;
  return true;
}
void update(uint8_t reg, uint8_t mask, uint8_t value) {
  bus::Wires guard;
  const int old = readByte(kCharger, reg);
  if (old < 0 || (old & mask) == value) return;
  Wire.beginTransmission(kCharger);
  Wire.write(reg);
  Wire.write((old & ~mask) | value);
  Wire.endTransmission();
}

// The charger starts with 2 A, the manufacturer allows 600 mA for this battery. Its watchdog would bring the
// 2 A back after 40 s, so it is off. Checked again with every poll: the charger resets itself when it loses power.
void limitCharging() {
  update(0x07, 0x30, 0x00);
  update(0x04, 0x7F, 512 / 64);
}

void read() {
  State next;
  limitCharging();
  const int status = readByte(kCharger, 0x0B);
  if (status >= 0) {
    next.usb = status & 0x04;
    const int charge = status >> 3 & 3;
    next.charging = charge == 1 || charge == 2;
    next.full = charge == 3;
  }
  int value;
  if (readWord(0x08, value)) next.millivolts = value;
  if (readWord(0x0C, value)) next.milliamps = static_cast<int16_t>(value);
  if (readWord(0x2C, value) && value <= 100) next.percent = value;
  if (readWord(next.charging ? 0x18 : 0x16, value) && value != 0xFFFF && (next.charging || next.milliamps < 0)) next.minutes = value;
  portENTER_CRITICAL(&mux);
  current = next;
  portEXIT_CRITICAL(&mux);
  // Small changes are for the next regular report.
  if (next.percent != sent.percent || next.usb != sent.usb || next.charging != sent.charging || next.full != sent.full ||
      abs(next.milliamps - sent.milliamps) > 60 || abs(next.millivolts - sent.millivolts) > 40) {
    sent = next;
    changed = true;
  }
}

[[noreturn]] void goToSleep() {
  // Radios, LEDs and NFC lose their power and stay that way.
  digitalWrite(board::kPower, LOW);
  pinMode(board::kNfcReset, OUTPUT);
  digitalWrite(board::kNfcReset, LOW);
  for (gpio_num_t pin : {board::kPower, board::kNfcReset, board::kLcdLight}) gpio_hold_en(pin);
  gpio_deep_sleep_hold_en();
  rtc_gpio_pullup_en(board::kSideKey);
  rtc_gpio_pulldown_dis(board::kSideKey);
  esp_sleep_enable_ext1_wakeup(1ULL << board::kSideKey, ESP_EXT1_WAKEUP_ANY_LOW);
  esp_sleep_enable_timer_wakeup(60 * 1000000ULL);  // See begin().
  esp_deep_sleep_start();
}
}  // namespace

void begin() {
  if (esp_sleep_get_wakeup_cause() == ESP_SLEEP_WAKEUP_TIMER) {
    // Asleep and only looking whether someone plugged it in meanwhile.
    const int status = readByte(kCharger, 0x0B);
    const bool usb = status >= 0 && (status & 0x04);
    if (!usb || sleptOnUsb) {
      sleptOnUsb = usb;
      goToSleep();
    }
  }
  Preferences prefs;
  if (prefs.begin("power", true)) {
    sleepMinutes = prefs.getInt("sleep", sleepMinutes);
    prefs.end();
  }
  read();
}

void touched() { touchedAt = millis(); }

void poll(bool connected) {
  static uint32_t last = 0;
  const uint32_t now = millis();
  if (now - last > kPollMs) {
    last = now;
    read();
  }
  if (connected || current.usb) touched();
  // Not with `now`, it is older than touchedAt after a slow read().
  if (sleepMinutes && current.percent >= 0 && !current.usb && millis() - touchedAt > sleepMinutes * 60000UL) sleep();
}

State state() {
  portENTER_CRITICAL(&mux);
  const State copy = current;
  portEXIT_CRITICAL(&mux);
  return copy;
}

bool takeChange() {
  const bool was = changed;
  changed = false;
  return was;
}

void describe(JsonObject out) {
  const State s = state();
  if (s.percent >= 0) out["pct"] = s.percent;
  out["mv"] = s.millivolts;
  out["ma"] = s.milliamps;
  if (s.minutes >= 0) out["min"] = s.minutes;
  out["usb"] = s.usb;
  out["chg"] = s.charging;
  out["full"] = s.full;
  out["sleep"] = sleepMinutes;
}

const char *apply(JsonObjectConst in) {
  const int minutes = in["sleep"] | -1;
  if (minutes < 0 || minutes > 240) return "bad_time";
  sleepMinutes = minutes;
  Preferences prefs;
  if (prefs.begin("power", false)) {
    prefs.putInt("sleep", minutes);
    prefs.end();
  }
  changed = true;
  return nullptr;
}

void sleep() {
  audio::shutdown();
  ble_link::disconnect();
  screen::off();
  while (digitalRead(board::kSideKey) == LOW) delay(10);  // Or it would wake up right away.
  delay(50);
  sleptOnUsb = current.usb;
  goToSleep();
}
}  // namespace power
#endif
