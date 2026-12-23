#include "ir_tx.h"

#include <Arduino.h>
#include <driver/rmt_rx.h>
#include <driver/rmt_tx.h>

#include <atomic>

#include "board.h"
#include "led.h"
#include "link.h"

namespace ir_tx {
namespace {
constexpr uint32_t kMaxTicks = 32767;  // 15 bit per half symbol at 1 µs.
constexpr uint32_t kKeepAliveMs = 700;
constexpr uint32_t kMaxHoldMs = 15000;

struct Job {
  std::shared_ptr<const IrSignal> signal;
  Source source;
  uint8_t variant;
};

QueueHandle_t queue;
rmt_channel_handle_t channel;
rmt_encoder_handle_t encoder;  // Only for `channel`: an encoder remembers its position.
std::atomic<uint32_t> latestJob{0};  // Bumped by press() and release(): older holds end.
std::atomic<uint32_t> heldJob{0};
Source heldBy = Source::kApp;  // Main loop only.
std::atomic<uint32_t> lastAlive{0};
uint8_t nextVariant = 0;

struct QueueItem {
  Job *job;
  uint32_t number;
};

std::vector<rmt_symbol_word_t> toSymbols(const std::vector<uint32_t> &timings) {
  std::vector<rmt_symbol_word_t> symbols;
  symbols.reserve(timings.size() / 2 + 8);
  bool second = false;
  auto push = [&](uint32_t level, uint32_t us) {
    if (!second) {
      rmt_symbol_word_t s{};
      s.level0 = level;
      s.duration0 = us;
      symbols.push_back(s);
    } else {
      symbols.back().level1 = level;
      symbols.back().duration1 = us;
    }
    second = !second;
  };
  for (size_t i = 0; i < timings.size(); i++) {
    uint32_t left = timings[i];
    const uint32_t level = i % 2 == 0;
    while (left > kMaxTicks) {
      push(level, kMaxTicks);
      left -= kMaxTicks;
    }
    if (left) push(level, left);
  }
  if (second) push(0, 1);  // A zero duration would end the transmission early.
  return symbols;
}

bool transmit(rmt_channel_handle_t ch, rmt_encoder_handle_t enc, const std::vector<uint32_t> &timings) {
  const auto symbols = toSymbols(timings);
  rmt_transmit_config_t cfg{};
  if (rmt_transmit(ch, enc, symbols.data(), symbols.size() * sizeof(symbols[0]), &cfg) == ESP_OK &&
      rmt_tx_wait_all_done(ch, 3000) == ESP_OK) {
    return true;
  }
  // Stop the hardware before the symbols it reads from are freed.
  rmt_disable(ch);
  rmt_enable(ch);
  return false;
}

// For the test commands, which may run while the IR task is sending.
void transmitOnce(rmt_channel_handle_t ch, const std::vector<uint32_t> &timings) {
  rmt_copy_encoder_config_t cfg{};
  rmt_encoder_handle_t own = nullptr;
  if (rmt_new_copy_encoder(&cfg, &own) != ESP_OK) return;
  transmit(ch, own, timings);
  rmt_del_encoder(own);
}

rmt_channel_handle_t makeChannel(gpio_num_t pin, bool loopback, bool emulateReceiver) {
  rmt_tx_channel_config_t cfg{};
  cfg.gpio_num = pin;
  cfg.clk_src = RMT_CLK_SRC_DEFAULT;
  cfg.resolution_hz = 1000000;
  cfg.mem_block_symbols = 48;
  cfg.trans_queue_depth = 1;
  cfg.flags.io_loop_back = loopback;
  cfg.flags.io_od_mode = emulateReceiver;
  cfg.flags.invert_out = emulateReceiver;
  rmt_channel_handle_t ch = nullptr;
  if (rmt_new_tx_channel(&cfg, &ch) != ESP_OK) return nullptr;
  return ch;
}

void setCarrier(rmt_channel_handle_t ch, uint32_t hz, float duty) {
  rmt_carrier_config_t cfg{};
  cfg.frequency_hz = hz;
  cfg.duty_cycle = duty;
  rmt_apply_carrier(ch, &cfg);
}

void report(Source source, uint32_t tag, const char *phase, int frames) {
  JsonDocument doc;
  doc["t"] = "ir.sent";
  doc["src"] = source == Source::kButton ? "button" : "app";
  doc["phase"] = phase;
  doc["tag"] = tag;
  if (frames) doc["n"] = frames;
  ble_link::send(doc);
}

bool stillHeld(uint32_t number, const Job &job, uint32_t startedAt) {
  if (heldJob != number || latestJob != number) return false;
  const uint32_t now = millis();
  if (now - startedAt > kMaxHoldMs) return false;
  return job.source == Source::kButton || now - lastAlive < kKeepAliveMs;
}

void run(void *) {
  uint32_t carrierHz = 0;
  float duty = 0;
  QueueItem item;
  for (;;) {
    xQueueReceive(queue, &item, portMAX_DELAY);
    std::unique_ptr<Job> job(item.job);
    const IrSignal &signal = *job->signal;
    const IrFrame &frame = signal.frames[job->variant % signal.frames.size()];
    const auto &repeat = frame.repeat.empty() ? frame.once : frame.repeat;
    if (signal.carrierHz != carrierHz || signal.duty != duty) {
      rmt_disable(channel);
      setCarrier(channel, signal.carrierHz, signal.duty);
      rmt_enable(channel);
      carrierHz = signal.carrierHz;
      duty = signal.duty;
    }
    led::setSending(true);
    report(job->source, signal.tag, "start", 0);
    const uint32_t startedAt = millis();
    bool ok = transmit(channel, encoder, frame.once);
    int sent = 1;
    while (ok && (sent <= signal.minRepeats || stillHeld(item.number, *job, startedAt))) {
      ok = transmit(channel, encoder, repeat);
      sent++;
    }
    led::setSending(false);
    report(job->source, signal.tag, "end", sent);
  }
}

struct RxResult {
  size_t count;
  bool last;
};

bool IRAM_ATTR onReceived(rmt_channel_handle_t, const rmt_rx_done_event_data_t *event, void *ctx) {
  BaseType_t woken = pdFALSE;
  const RxResult result{event->num_symbols, true};
  xQueueSendFromISR(static_cast<QueueHandle_t>(ctx), &result, &woken);
  return woken == pdTRUE;
}
}  // namespace

void begin() {
  queue = xQueueCreate(8, sizeof(QueueItem));
  rmt_copy_encoder_config_t enc{};
  ESP_ERROR_CHECK(rmt_new_copy_encoder(&enc, &encoder));
  channel = makeChannel(board::kIrTx, false, false);
  configASSERT(channel);
  setCarrier(channel, 38000, 0.33f);
  ESP_ERROR_CHECK(rmt_enable(channel));
#if defined(BOARD_T_EMBED) && defined(IR_DRY_RUN)
  gpio_reset_pin(board::kIrTx);  // Takes the LED off the channel: there is no spare pin to send on.
#endif
  xTaskCreatePinnedToCore(run, "ir_tx", 6144, nullptr, 5, nullptr, 1);
}

bool press(std::shared_ptr<const IrSignal> signal, Source source, bool hold) {
  const uint32_t number = ++latestJob;
  lastAlive = millis();
  heldBy = source;
  heldJob = hold ? number : 0;
  QueueItem item{new Job{std::move(signal), source, nextVariant++}, number};
  if (xQueueSend(queue, &item, 0) == pdTRUE) return true;
  delete item.job;
  return false;
}

void release(Source source) {
  if (heldBy == source) heldJob = 0;
}
void releaseAll() { heldJob = 0; }
void keepAlive() { lastAlive = millis(); }

std::vector<uint32_t> loopback(const IrSignal &signal, gpio_num_t pin) {
  std::vector<uint32_t> out;
  std::vector<rmt_symbol_word_t> buffer(700);
  QueueHandle_t done = xQueueCreate(2, sizeof(RxResult));

  rmt_rx_channel_config_t rxCfg{};
  rxCfg.gpio_num = pin;
  rxCfg.clk_src = RMT_CLK_SRC_DEFAULT;
  rxCfg.resolution_hz = 1000000;
  rxCfg.mem_block_symbols = 96;
  rmt_channel_handle_t rx = nullptr;
  rmt_channel_handle_t tx = nullptr;
  if (rmt_new_rx_channel(&rxCfg, &rx) == ESP_OK && (tx = makeChannel(pin, true, false)) != nullptr) {
    setCarrier(tx, signal.carrierHz, signal.duty);
    // The demodulator needs a lower frequency than the real carrier to bridge its pauses.
    setCarrier(rx, 25000, signal.duty);
    rmt_rx_event_callbacks_t callbacks{};
    callbacks.on_recv_done = onReceived;
    rmt_rx_register_event_callbacks(rx, &callbacks, done);
    rmt_enable(rx);
    rmt_enable(tx);
    rmt_receive_config_t receive{};
    receive.signal_range_min_ns = 1000;
    receive.signal_range_max_ns = 30000000;
    rmt_receive(rx, buffer.data(), buffer.size() * sizeof(buffer[0]), &receive);
    transmitOnce(tx, signal.frames[0].once);
    RxResult result{};
    if (xQueueReceive(done, &result, pdMS_TO_TICKS(200)) == pdTRUE) {
      for (size_t i = 0; i < result.count; i++) {
        if (buffer[i].duration0) out.push_back(buffer[i].duration0);
        if (buffer[i].duration1) out.push_back(buffer[i].duration1);
      }
    }
    rmt_disable(tx);
    rmt_disable(rx);
  }
  if (tx) rmt_del_channel(tx);
  if (rx) rmt_del_channel(rx);
  vQueueDelete(done);
  gpio_reset_pin(pin);
  return out;
}

void emulateReceiver(const std::vector<uint32_t> &timings, gpio_num_t pin) {
  rmt_channel_handle_t tx = makeChannel(pin, true, true);
  if (!tx) return;
  gpio_pullup_en(pin);
  rmt_enable(tx);
  transmitOnce(tx, timings);
  delay(60);  // Let the learner see the closing silence before the pin is released.
  rmt_disable(tx);
  rmt_del_channel(tx);
}
}  // namespace ir_tx
