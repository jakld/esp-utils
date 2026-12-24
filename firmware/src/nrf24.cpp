#include "nrf24.h"
#ifdef BOARD_T_EMBED
#include <Arduino.h>

#include <atomic>

#include "board.h"
#include "bus.h"
#include "link.h"
#include "screen.h"

namespace nrf24 {
namespace {
constexpr int kChannels = 126;  // 2400 to 2525 MHz
constexpr int kPasses = 12;
bool found = false;
std::atomic<uint32_t> until{0};  // 0: off
TaskHandle_t task = nullptr;

uint8_t command(uint8_t first, uint8_t second) {
  bus::Guard guard;
  SPI.beginTransaction(SPISettings(8000000, MSBFIRST, SPI_MODE0));
  digitalWrite(board::kNrfCs, LOW);
  SPI.transfer(first);
  const uint8_t out = SPI.transfer(second);
  digitalWrite(board::kNrfCs, HIGH);
  SPI.endTransaction();
  return out;
}
uint8_t get(uint8_t reg) { return command(reg, 0xFF); }
void set(uint8_t reg, uint8_t value) { command(0x20 | reg, value); }

void run(void *) {
  static float level[kChannels];
  for (;;) {
    ulTaskNotifyTake(pdTRUE, portMAX_DELAY);
    memset(level, 0, sizeof(level));
    set(0x01, 0x00);  // No automatic answers: this never sends.
    set(0x06, 0x0E);  // 2 Mbit/s, widest filter.
    set(0x00, 0x03);  // On, receiver.
    delay(5);
    screen::setActivity(screen::Activity::kNrf, "2400–2525 MHz");
    while (until && static_cast<int32_t>(millis() - until) < 0) {
      uint8_t hits[kChannels] = {};
      for (int pass = 0; pass < kPasses; pass++) {
        for (int channel = 0; channel < kChannels; channel++) {
          set(0x05, channel);
          digitalWrite(board::kNrfCe, HIGH);
          delayMicroseconds(180);
          digitalWrite(board::kNrfCe, LOW);
          hits[channel] += get(0x09) & 1;  // Stronger than -64 dBm.
        }
        vTaskDelay(1);
      }
      uint8_t bars[kChannels];
      JsonDocument doc;
      doc["t"] = "nrf.spectrum";
      auto levels = doc["level"].to<JsonArray>();
      for (int i = 0; i < kChannels; i++) {
        const float now = 255.0f * hits[i] / kPasses;
        level[i] = std::max(now, level[i] * 0.86f);  // Bluetooth hops too fast to see without an afterglow.
        bars[i] = level[i];
        levels.add(bars[i]);
      }
      screen::setBars(screen::Activity::kNrf, bars, kChannels);
      ble_link::send(doc);
    }
    until = 0;
    set(0x00, 0x00);
    screen::clearActivity(screen::Activity::kNrf);
    JsonDocument doc;
    doc["t"] = "nrf.idle";
    ble_link::send(doc);
  }
}
}  // namespace

void begin() {
  delay(5);
  set(0x05, 0x4C);
  const bool first = get(0x05) == 0x4C;
  set(0x05, 0x02);
  found = first && get(0x05) == 0x02;
  if (found) xTaskCreatePinnedToCore(run, "nrf24", 6144, nullptr, 2, &task, 1);
}
bool present() { return found; }

const char *scan(JsonObjectConst in) {
  if (!found) return "no_chip";
  if (!(in["on"] | true)) return stop(), nullptr;
  until = std::max<uint32_t>(1, millis() + 300000);
  xTaskNotifyGive(task);
  return nullptr;
}
void stop() { until = 0; }
}  // namespace nrf24
#endif
