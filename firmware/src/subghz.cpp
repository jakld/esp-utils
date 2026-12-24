#include "subghz.h"
#ifdef BOARD_T_EMBED
#include <Arduino.h>
#include <Preferences.h>
#include <driver/rmt_rx.h>
#include <driver/rmt_tx.h>
#include <esp_heap_caps.h>
#include <freertos/stream_buffer.h>

#include <atomic>

#include "board.h"
#include "bus.h"
#include "led.h"
#include "link.h"
#include "screen.h"

std::shared_ptr<SubSignal> SubSignal::parse(JsonObjectConst in, const char *&error) {
  auto out = std::make_shared<SubSignal>();
  error = "bad_signal";
  if (!in["hz"].is<uint32_t>() || !in["raw"].is<JsonArrayConst>()) return nullptr;
  out->hz = in["hz"];
  out->tag = in["tag"] | 0;
  const int repeat = in["rep"] | 5;
  if (repeat < 1 || repeat > 20) return nullptr;
  out->repeat = repeat;
  uint32_t total = 0;
  for (JsonVariantConst v : in["raw"].as<JsonArrayConst>()) {
    if (!v.is<uint32_t>()) return nullptr;
    const uint32_t us = v;
    const bool mark = out->timings.size() % 2 == 0;
    if (us < 40 || us > (mark ? 30000u : 200000u) || (total += us) > 1000000) return nullptr;
    out->timings.push_back(us);
  }
  if (out->timings.size() < 8 || out->timings.size() > 1200 || out->timings.size() % 2) return nullptr;
  // Bands and limits: ETSI EN 300 220, the only ones where a remote needs no licence in the whole EU.
  if (!(out->hz >= 433050000 && out->hz <= 434790000) && !(out->hz >= 868000000 && out->hz <= 868600000)) {
    error = "band";
    return nullptr;
  }
  if (subghz::looksRolling(out->timings)) {
    error = "rolling";
    return nullptr;
  }
  error = nullptr;
  return out;
}

namespace subghz {
namespace {
constexpr uint32_t kKeepAliveMs = 700;
constexpr uint32_t kMaxSendMs = 4000;  // Per press, held or not.
constexpr uint32_t kGapUs = 4000;       // A longer pause ends a frame.
constexpr uint32_t kNoiseUs = 90;       // Remotes use 150 µs and more.
constexpr size_t kMinEntries = 20, kMaxEntries = 600;
constexpr size_t kDmaSymbols = 1024;

enum class Mode : uint8_t { kIdle, kListen, kScan };
struct Job {
  std::shared_ptr<const SubSignal> signal;
  Source source;
  uint32_t number;
};

bool found = false;
std::atomic<Mode> wanted{Mode::kIdle};
std::atomic<uint32_t> listenHz{433920000}, scanFrom{433050000}, scanTo{434790000};
std::atomic<uint32_t> listenUntil{0};
std::atomic<uint32_t> revision{0};  // Bumped with every new order.
std::atomic<uint32_t> latestJob{0}, heldJob{0}, lastAlive{0}, abortedJob{0};
std::atomic<uint8_t> powerLevel{2};
Source heldBy = Source::kApp;
QueueHandle_t jobs;

// CC1101

struct Select {
  bus::Guard guard;
  Select() {
    SPI.beginTransaction(SPISettings(4000000, MSBFIRST, SPI_MODE0));
    digitalWrite(board::kSubCs, LOW);
    for (int i = 0; i < 200 && digitalRead(board::kMiso); i++) delayMicroseconds(5);  // Its crystal starts.
  }
  ~Select() {
    digitalWrite(board::kSubCs, HIGH);
    SPI.endTransaction();
  }
};
void set(uint8_t reg, uint8_t value) {
  Select s;
  SPI.transfer(reg);
  SPI.transfer(value);
}
uint8_t status(uint8_t reg) {
  Select s;
  SPI.transfer(reg | 0xC0);
  return SPI.transfer(0);
}
void strobe(uint8_t command) {
  Select s;
  SPI.transfer(command);
}
constexpr uint8_t kReset = 0x30, kRx = 0x34, kTx = 0x35, kIdle = 0x36, kPowerDown = 0x39;

void setFrequency(uint32_t hz) {
  const uint32_t word = (static_cast<uint64_t>(hz) << 16) / 26000000;
  set(0x0D, word >> 16);
  set(0x0E, word >> 8);
  set(0x0F, word);
  // Each band has its own antenna filter.
  const bool low = hz < 350000000, high = hz > 700000000;
  digitalWrite(board::kSubSwitch1, high ? LOW : HIGH);
  digitalWrite(board::kSubSwitch0, low ? LOW : HIGH);
}

void setup() {
  strobe(kReset);
  delay(2);
  static const uint8_t kRegisters[][2] = {
      {0x00, 0x2E}, {0x02, 0x0D},  // GDO2 off, GDO0 carries the demodulated signal.
      {0x03, 0x47}, {0x07, 0x04}, {0x08, 0x32}, {0x0B, 0x06}, {0x0C, 0x00},
      {0x10, 0x67}, {0x11, 0x32}, {0x12, 0x30}, {0x13, 0x00}, {0x14, 0x00},  // OOK, 270 kHz wide
      {0x17, 0x00}, {0x18, 0x18}, {0x19, 0x18}, {0x1B, 0x07}, {0x1C, 0x00}, {0x1D, 0x91},
      {0x20, 0xFB}, {0x21, 0xB6}, {0x22, 0x11}, {0x23, 0xE9}, {0x24, 0x2A}, {0x25, 0x00}, {0x26, 0x1F},
      {0x2C, 0x88}, {0x2D, 0x31}, {0x2E, 0x09},
  };
  for (const auto &r : kRegisters) set(r[0], r[1]);
}

int rssi() {
  const int raw = static_cast<int8_t>(status(0x34));
  return raw / 2 - 74;
}

// Sending

// Share of the time a band may be used, as a budget that fills up again: 10 % at 433 MHz, 1 % at 868 MHz.
bool takeBudget(uint32_t hz, uint32_t ms) {
  // Kept over restarts and sleep, or each of them would fill it up. After power-on this memory holds anything.
  static RTC_NOINIT_ATTR struct { uint32_t left[2], check; } kept;
  static uint32_t at[2] = {};
  const int band = hz > 700000000;
  constexpr uint32_t kMost[2] = {18000, 5000}, kStart[2] = {8000, 2000};  // ms
  constexpr float kRate[2] = {0.095f, 0.0085f};  // With what is saved up, no hour gets above its share.
  auto sum = [] { return kept.left[0] ^ kept.left[1] << 1 ^ 0x5AB6D417; };
  if (kept.check != sum() || kept.left[0] > kMost[0] || kept.left[1] > kMost[1]) std::copy(kStart, kStart + 2, kept.left);
  const uint32_t now = millis();
  const uint32_t have = std::min<float>(kMost[band], kept.left[band] + (now - at[band]) * kRate[band]);
  at[band] = now;
  const bool enough = have >= ms;
  kept.left[band] = enough ? have - ms : have;
  kept.check = sum();
  return enough;
}

std::vector<rmt_symbol_word_t> toSymbols(const std::vector<uint32_t> &timings) {
  std::vector<rmt_symbol_word_t> out;
  uint32_t half = 0;
  auto push = [&](uint32_t level, uint32_t us) {
    if (half++ % 2 == 0) {
      rmt_symbol_word_t s{};
      s.level0 = level;
      s.duration0 = us;
      out.push_back(s);
    } else {
      out.back().level1 = level;
      out.back().duration1 = us;
    }
  };
  for (size_t i = 0; i < timings.size(); i++)
    for (uint32_t left = timings[i]; left;) {
      const uint32_t part = std::min<uint32_t>(left, 32000);
      push(i % 2 == 0, part);
      left -= part;
    }
  if (half % 2) push(0, 1);
  return out;
}

void report(const Job &job, const char *phase, int frames) {
  JsonDocument doc;
  doc["t"] = "sub.sent";
  doc["src"] = job.source == Source::kButton ? "button" : "app";
  doc["phase"] = phase;
  doc["tag"] = job.signal->tag;
  if (frames) doc["n"] = frames;
  ble_link::send(doc);
}

bool stillHeld(const Job &job) {
  if (heldJob != job.number || latestJob != job.number) return false;
  return job.source == Source::kButton || millis() - lastAlive < kKeepAliveMs;
}

// The phone that wanted it is gone.
bool aborted(const Job &job) { return job.source == Source::kApp && static_cast<int32_t>(abortedJob - job.number) >= 0; }

void transmit(const Job &job) {
  const auto symbols = toSymbols(job.signal->timings);
  uint32_t frameMs = 0;
  for (uint32_t us : job.signal->timings) frameMs += us;
  frameMs = frameMs / 1000 + 1;

  rmt_tx_channel_config_t cfg{};
  cfg.gpio_num = board::kSubData;
  cfg.clk_src = RMT_CLK_SRC_DEFAULT;
  cfg.resolution_hz = 1000000;
  cfg.mem_block_symbols = 48;
  cfg.trans_queue_depth = 1;
  rmt_channel_handle_t channel = nullptr;
  rmt_encoder_handle_t encoder = nullptr;
  rmt_copy_encoder_config_t copy{};
  strobe(kIdle);
  set(0x02, 0x2E);  // Before the ESP drives the same wire.
  if (rmt_new_tx_channel(&cfg, &channel) != ESP_OK || rmt_new_copy_encoder(&copy, &encoder) != ESP_OK) {
    if (channel) rmt_del_channel(channel);
    return report(job, "end", 0);
  }
  rmt_enable(channel);
  setFrequency(job.signal->hz);
  const bool high = job.signal->hz > 700000000;
  static const uint8_t kPower[2][3] = {{0x12, 0x60, 0xC0}, {0x03, 0x50, 0xC2}};  // -30, 0, 10 dBm
  {
    Select s;
    SPI.transfer(0x7E);
    SPI.transfer(0);  // Level for "off", then for "on".
    SPI.transfer(kPower[high][powerLevel]);
  }
  led::setSending(true);
  screen::setSending(true);
  report(job, "start", 0);
  strobe(kTx);
  delay(2);
  const uint32_t startedAt = millis();
  int sent = 0;
  while ((sent < job.signal->repeat || stillHeld(job)) && !aborted(job)) {
    if (sent && millis() - startedAt + frameMs > kMaxSendMs) break;
    if (!takeBudget(job.signal->hz, frameMs)) break;
    rmt_transmit_config_t once{};
    if (rmt_transmit(channel, encoder, symbols.data(), symbols.size() * sizeof(symbols[0]), &once) != ESP_OK ||
        rmt_tx_wait_all_done(channel, 1500) != ESP_OK) break;
    sent++;
  }
  strobe(kIdle);
  rmt_disable(channel);
  rmt_del_channel(channel);
  rmt_del_encoder(encoder);
  gpio_reset_pin(board::kSubData);
  gpio_set_pull_mode(board::kSubData, GPIO_FLOATING);
  set(0x02, 0x0D);
  led::setSending(false);
  screen::setSending(false);
  report(job, "end", sent);
}

// Receiving. Without a signal the demodulator puts out noise all the time. So the pulses are cut into frames of
// plausible lengths, and only a frame that comes twice counts.

struct Receiver {
  rmt_channel_handle_t channel = nullptr;
  StreamBufferHandle_t stream = nullptr;
  rmt_symbol_word_t *buffer = nullptr;
  std::atomic<bool> ended{false};
  std::vector<uint32_t> frame, previous;
  uint32_t previousAt = 0, reportedAt = 0;
  std::vector<uint32_t> reported;
  int peak = -120;
  bool level = false;
  uint32_t run = 0;

  static bool IRAM_ATTR onDone(rmt_channel_handle_t, const rmt_rx_done_event_data_t *event, void *ctx) {
    auto *self = static_cast<Receiver *>(ctx);
    BaseType_t woken = pdFALSE;
    xStreamBufferSendFromISR(self->stream, event->received_symbols, event->num_symbols * sizeof(rmt_symbol_word_t), &woken);
    if (event->flags.is_last) self->ended = true;
    return woken == pdTRUE;
  }

  void arm() {
    ended = false;
    rmt_receive_config_t cfg{};
    cfg.signal_range_min_ns = 3000;
    cfg.signal_range_max_ns = 30000000;
    cfg.flags.en_partial_rx = true;
    rmt_receive(channel, buffer, kDmaSymbols * sizeof(rmt_symbol_word_t), &cfg);
  }

  bool open() {
    buffer = static_cast<rmt_symbol_word_t *>(heap_caps_calloc(kDmaSymbols, sizeof(rmt_symbol_word_t), MALLOC_CAP_DMA | MALLOC_CAP_INTERNAL));
    stream = xStreamBufferCreate(16 * 1024, 4);
    rmt_rx_channel_config_t cfg{};
    cfg.gpio_num = board::kSubData;
    cfg.clk_src = RMT_CLK_SRC_DEFAULT;
    cfg.resolution_hz = 1000000;
    cfg.mem_block_symbols = 256;
    cfg.flags.with_dma = true;
    if (!buffer || !stream || rmt_new_rx_channel(&cfg, &channel) != ESP_OK) {
      channel = nullptr;
      return false;
    }
    rmt_rx_event_callbacks_t callbacks{};
    callbacks.on_recv_done = onDone;
    rmt_rx_register_event_callbacks(channel, &callbacks, this);
    rmt_enable(channel);
    arm();
    return true;
  }

  ~Receiver() {
    if (channel) {
      rmt_disable(channel);
      rmt_del_channel(channel);
    }
    if (stream) vStreamBufferDelete(stream);
    free(buffer);
  }

  static bool same(const std::vector<uint32_t> &a, const std::vector<uint32_t> &b) {
    if (a.size() != b.size()) return false;
    for (size_t i = 0; i + 1 < a.size(); i++)  // The last pause may be cut off.
      if (abs(static_cast<int>(a[i] - b[i])) > std::max<int>(100, a[i] / 4)) return false;
    return true;
  }

  void finishFrame(uint32_t gap) {
    if (frame.size() % 2) frame.push_back(gap);
    const uint32_t now = millis();
    if (frame.size() >= kMinEntries && gap >= kGapUs) {
      if (now - previousAt < 1000 && same(frame, previous)) {
        // One press sends the same frame many times and is one signal.
        if (now - reportedAt > 700 || !same(frame, reported)) {
          JsonDocument doc;
          doc["t"] = "sub.signal";
          doc["hz"] = listenHz.load();
          doc["rssi"] = peak;
          doc["rolling"] = looksRolling(frame);
          auto raw = doc["raw"].to<JsonArray>();
          for (uint32_t us : frame) raw.add(us);
          ble_link::send(doc);
          reported = frame;
        }
        reportedAt = now;
      }
      previous = frame;
      previousAt = now;
    }
    frame.clear();
  }

  void add(bool high, uint32_t us) {
    if (high) {
      if (us < kNoiseUs || us > 12000 || frame.size() >= kMaxEntries) return frame.clear();
      if (frame.size() % 2) return frame.clear();
      frame.push_back(us);
    } else if (frame.size() % 2) {
      if (us < kNoiseUs) return frame.clear();
      if (us >= kGapUs) return finishFrame(us);
      frame.push_back(us);
    }
  }

  void poll() {
    rmt_symbol_word_t chunk[64];
    size_t n;
    while ((n = xStreamBufferReceive(stream, chunk, sizeof(chunk), 0) / sizeof(chunk[0]))) {
      for (size_t i = 0; i < n; i++) {
        if (chunk[i].duration0) add(chunk[i].level0, chunk[i].duration0);
        if (chunk[i].duration1) add(chunk[i].level1, chunk[i].duration1);
      }
    }
    if (ended) {
      finishFrame(30000);
      arm();
    }
  }
};

void runListen() {
  const uint32_t started = revision;
  const uint32_t hz = listenHz;
  char label[16];
  snprintf(label, sizeof(label), "%lu.%02lu MHz", hz / 1000000, hz / 10000 % 100);
  screen::setActivity(screen::Activity::kSubListen, label);
  const char *end = "sub.idle";
  {
    Receiver receiver;
    strobe(kIdle);
    setFrequency(hz);
    set(0x02, 0x0D);
    if (receiver.open()) {
      strobe(kRx);
      uint8_t history[64] = {};
      uint32_t levelAt = 0;
      while (revision == started && uxQueueMessagesWaiting(jobs) == 0) {
        receiver.poll();
        const int now = rssi();
        receiver.peak = std::max(now, receiver.peak - 1);
        if (millis() - levelAt > 100) {
          levelAt = millis();
          memmove(history, history + 1, sizeof(history) - 1);
          history[sizeof(history) - 1] = constrain((receiver.peak + 100) * 4, 0, 255);
          screen::setBars(screen::Activity::kSubListen, history, sizeof(history));
          JsonDocument doc;
          doc["t"] = "sub.level";
          doc["rssi"] = receiver.peak;
          ble_link::send(doc);
        }
        if (static_cast<int32_t>(millis() - listenUntil) >= 0) {
          wanted = Mode::kIdle;
          break;
        }
        vTaskDelay(pdMS_TO_TICKS(4));
      }
    } else {
      wanted = Mode::kIdle;
    }
    strobe(kIdle);
  }
  if (wanted == Mode::kIdle) {
    screen::clearActivity(screen::Activity::kSubListen);
    JsonDocument doc;
    doc["t"] = end;
    ble_link::send(doc);
  }
}

void runScan() {
  constexpr int kSteps = 96;
  const uint32_t started = revision;
  const uint32_t from = scanFrom, to = scanTo;
  char label[24];
  snprintf(label, sizeof(label), "%lu–%lu MHz", from / 1000000, (to + 999999) / 1000000);
  screen::setActivity(screen::Activity::kSubScan, label);
  set(0x02, 0x2E);
  while (revision == started && uxQueueMessagesWaiting(jobs) == 0) {
    uint8_t bars[kSteps];
    JsonDocument doc;
    doc["t"] = "sub.spectrum";
    doc["from"] = from;
    doc["to"] = to;
    auto levels = doc["rssi"].to<JsonArray>();
    for (int i = 0; i < kSteps && revision == started; i++) {
      strobe(kIdle);
      setFrequency(from + static_cast<uint64_t>(to - from) * i / (kSteps - 1));
      strobe(kRx);
      delayMicroseconds(1100);
      const int level = rssi();
      levels.add(level);
      bars[i] = constrain((level + 100) * 4, 0, 255);
      if (i % 8 == 7) vTaskDelay(1);
    }
    if (revision != started) break;
    screen::setBars(screen::Activity::kSubScan, bars, kSteps);
    ble_link::send(doc);
    if (static_cast<int32_t>(millis() - listenUntil) >= 0) {
      wanted = Mode::kIdle;
      break;
    }
    vTaskDelay(pdMS_TO_TICKS(20));
  }
  strobe(kIdle);
  if (wanted == Mode::kIdle) {
    screen::clearActivity(screen::Activity::kSubScan);
    JsonDocument doc;
    doc["t"] = "sub.idle";
    ble_link::send(doc);
  }
}

void run(void *) {
  for (;;) {
    Job *job = nullptr;
    if (xQueueReceive(jobs, &job, pdMS_TO_TICKS(20)) == pdTRUE) {
      if (!aborted(*job)) transmit(*job);
      delete job;
    } else if (wanted == Mode::kListen) {
      runListen();
    } else if (wanted == Mode::kScan) {
      runScan();
    }
  }
}

void order(Mode mode, uint32_t ms) {
  const Mode before = wanted;
  listenUntil = millis() + ms;
  wanted = mode;
  revision++;
  if (before == Mode::kScan && mode != Mode::kScan) screen::clearActivity(screen::Activity::kSubScan);
  if (before == Mode::kListen && mode != Mode::kListen) screen::clearActivity(screen::Activity::kSubListen);
}
}  // namespace

namespace {
// Somfy and others: every timing is one or two halves of a bit, so the periods are two, three or four halves long.
// Remotes with fixed codes have shorter codes, or a period that is always the same.
bool looksManchester(const std::vector<uint32_t> &timings) {
  for (size_t from = 0; from < timings.size(); from++) {
    const uint32_t half = timings[from];
    if (half < 200 || half > 1500) continue;
    size_t halves = 0;
    bool shortPeriod = false, longPeriod = false;
    int before = 0;
    for (size_t i = from; i < timings.size(); i++) {
      const float n = static_cast<float>(timings[i]) / half;
      const int now = n > 0.7f && n < 1.35f ? 1 : n > 1.55f && n < 2.5f ? 2 : 0;
      if (!now) break;
      halves += now;
      shortPeriod |= before + now == 2 && before;
      longPeriod |= before + now == 4;
      before = now;
    }
    if (halves >= 96 && shortPeriod && longPeriod) return true;
  }
  return false;
}
}  // namespace

bool looksRolling(const std::vector<uint32_t> &timings) {
  if (looksManchester(timings)) return true;
  // KeeLoq (66 bits), FLO R (52 bits) and relatives: each of the same length, told apart by the length of the mark.
  // Fixed codes of that size (self-learning sockets) vary the pause instead.
  std::vector<uint32_t> bits;
  size_t best = 0, count = 0;
  uint32_t shortest = 0, longest = 0;
  for (size_t i = 0; i + 1 < timings.size(); i += 2) {
    const uint32_t mark = timings[i], period = mark + timings[i + 1];
    const uint32_t reference = count ? bits.back() : period;
    if (count && abs(static_cast<int>(period - reference)) > static_cast<int>(reference / 5)) {
      count = 0;
      bits.clear();
    }
    if (count == 0) shortest = longest = mark;
    bits.push_back(period);
    shortest = std::min(shortest, mark);
    longest = std::max(longest, mark);
    count++;
    if (longest > shortest * 3 / 2) best = std::max(best, count);
  }
  return best >= 50;
}

void begin() {
  pinMode(board::kSubSwitch0, OUTPUT);
  pinMode(board::kSubSwitch1, OUTPUT);
  pinMode(board::kSubData, INPUT);
  strobe(kReset);
  delay(2);
  const uint8_t version = status(0x31);
  found = version != 0 && version != 0xFF;
  if (!found) return;
  setup();
  Preferences prefs;
  if (prefs.begin("sub", true)) {
    powerLevel = std::min<uint8_t>(2, prefs.getUChar("power", 2));
    prefs.end();
  }
  jobs = xQueueCreate(4, sizeof(Job *));
  xTaskCreatePinnedToCore(run, "subghz", 8192, nullptr, 4, nullptr, 1);
}

bool present() { return found; }

const char *press(std::shared_ptr<const SubSignal> signal, Source source, bool hold) {
  if (!found) return "no_chip";
  const uint32_t number = ++latestJob;
  lastAlive = millis();
  heldBy = source;
  heldJob = hold ? number : 0;
  Job *job = new Job{std::move(signal), source, number};
  if (xQueueSend(jobs, &job, 0) == pdTRUE) return nullptr;
  delete job;
  return "busy";
}
void release(Source source) {
  if (heldBy == source) heldJob = 0;
}
void abortApp() {
  release(Source::kApp);
  abortedJob = latestJob.load();
}
void keepAlive() { lastAlive = millis(); }

namespace {
bool receivable(uint32_t hz) {
  return (hz >= 300000000 && hz <= 348000000) || (hz >= 387000000 && hz <= 464000000) || (hz >= 779000000 && hz <= 928000000);
}
}  // namespace

const char *listen(JsonObjectConst in) {
  if (!found) return "no_chip";
  if (!(in["on"] | true)) return stop(), nullptr;
  const uint32_t hz = in["hz"] | 433920000u;
  const int timeout = in["timeout"] | 30000;
  if (!receivable(hz)) return "band";
  if (timeout < 500 || timeout > 300000) return "bad_timeout";
  listenHz = hz;
  order(Mode::kListen, timeout);
  return nullptr;
}

const char *scan(JsonObjectConst in) {
  if (!found) return "no_chip";
  if (!(in["on"] | true)) return stop(), nullptr;
  const uint32_t from = in["from"] | 433050000u, to = in["to"] | 434790000u;
  if (!receivable(from) || !receivable(to) || to <= from || to - from > 150000000) return "band";
  scanFrom = from;
  scanTo = to;
  order(Mode::kScan, 300000);
  return nullptr;
}

const char *configure(JsonObjectConst in) {
  const int level = in["power"] | -1;
  if (level < 0 || level > 2) return "bad_power";
  powerLevel = level;
  Preferences prefs;
  if (prefs.begin("sub", false)) {
    prefs.putUChar("power", level);
    prefs.end();
  }
  return nullptr;
}

void stop() {
  if (found && wanted != Mode::kIdle) order(Mode::kIdle, 0);
}

void describe(JsonObject out) { out["power"] = powerLevel.load(); }
}  // namespace subghz
#endif
