#include "ir_rx.h"

#include <Arduino.h>
#include <driver/rmt_rx.h>

#include <vector>

#include "link.h"

namespace ir_rx {
namespace {
constexpr size_t kMaxSymbols = 600;
constexpr size_t kMinSymbols = 6;  // Shorter captures are ambient noise.
#ifdef BOARD_T_EMBED
constexpr uint32_t kMinMarkUs = 150;  // Sensors of phones and vacuum robots flash shorter than any remote.
constexpr uint32_t kSilenceUs = 14000;  // The open receiver sees such sensors every 15 ms, a frame must end between them.
#else
constexpr uint32_t kMinMarkUs = 0;
constexpr uint32_t kSilenceUs = 20000;
#endif
rmt_channel_handle_t channel = nullptr;
QueueHandle_t done = nullptr;
std::vector<rmt_symbol_word_t> buffer;
uint32_t startedAt = 0;
uint32_t timeout = 0;

bool IRAM_ATTR onReceived(rmt_channel_handle_t, const rmt_rx_done_event_data_t *event, void *) {
  BaseType_t woken = pdFALSE;
  const size_t count = event->num_symbols;
  xQueueOverwriteFromISR(done, &count, &woken);
  return woken == pdTRUE;
}

void listen() {
  rmt_receive_config_t cfg{};
  cfg.signal_range_min_ns = 3000;
  cfg.signal_range_max_ns = kSilenceUs * 1000;  // Ends a frame.
  rmt_receive(channel, buffer.data(), buffer.size() * sizeof(buffer[0]), &cfg);
}

// Marks and spaces in turn, without the flashes that are too short to be part of a signal.
std::vector<uint32_t> clean(size_t count) {
  std::vector<uint32_t> out;
  auto add = [&](bool mark, uint32_t us) {
    if (us == 0) return;
    if (mark && us < kMinMarkUs) mark = false;
    if (out.empty() && !mark) return;
    if (mark == (out.size() % 2 == 0)) out.push_back(us);
    else out.back() += us;
  };
  for (size_t i = 0; i < count; i++) {
    add(true, buffer[i].duration0);
    add(false, buffer[i].duration1);
  }
  if (out.size() % 2 == 0 && !out.empty()) out.pop_back();  // The pause up to a flash after the signal.
  return out;
}

void finish(const char *type) {
  JsonDocument doc;
  doc["t"] = type;
  ble_link::send(doc);
}
}  // namespace

bool active() { return channel != nullptr; }

bool start(gpio_num_t pin, uint32_t timeoutMs) {
  stop();
  if (!done) done = xQueueCreate(1, sizeof(size_t));
  xQueueReset(done);
  buffer.resize(kMaxSymbols);
  rmt_rx_channel_config_t cfg{};
  cfg.gpio_num = pin;
  cfg.clk_src = RMT_CLK_SRC_DEFAULT;
  cfg.resolution_hz = 1000000;
  cfg.mem_block_symbols = 96;
  cfg.flags.invert_in = true;  // Receivers pull low during a mark.
  if (rmt_new_rx_channel(&cfg, &channel) != ESP_OK) {
    channel = nullptr;
    return false;
  }
  gpio_pullup_en(pin);
  rmt_rx_event_callbacks_t callbacks{};
  callbacks.on_recv_done = onReceived;
  rmt_rx_register_event_callbacks(channel, &callbacks, nullptr);
  rmt_enable(channel);
  startedAt = millis();
  timeout = timeoutMs;
  listen();
  return true;
}

void stop() {
  if (!channel) return;
  rmt_disable(channel);
  rmt_del_channel(channel);
  channel = nullptr;
}

void poll() {
  if (!channel) return;
  size_t count;
  if (xQueueReceive(done, &count, 0) == pdTRUE) {
    const auto timings = clean(count);
    if (timings.size() < kMinSymbols * 2 - 1) {
      listen();
    } else {
      JsonDocument doc;
      doc["t"] = "ir.learned";
      auto raw = doc["raw"].to<JsonArray>();
      for (uint32_t us : timings) raw.add(us);
      stop();
      ble_link::send(doc);
      return;
    }
  }
  if (millis() - startedAt > timeout) {
    stop();
    finish("ir.learn_timeout");
  }
}
}  // namespace ir_rx
