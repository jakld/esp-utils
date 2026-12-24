#include "audio.h"
#ifdef BOARD_T_EMBED
#include <Arduino.h>
#include <driver/i2s_pdm.h>
#include <driver/i2s_std.h>

#include <atomic>

#include "board.h"
#include "bus.h"
#include "led.h"
#include "link.h"
#include "screen.h"
#include "storage.h"

namespace audio {
namespace {
constexpr int kRate = 16000;
constexpr int kBlock = 512;
constexpr int kBands = 24;
constexpr uint32_t kMaxRecordMs = 30 * 60 * 1000;

// Microphone

std::atomic<bool> listening{false}, recording{false}, micBusy{false};
TaskHandle_t micTask = nullptr;

struct WavHeader {
  char riff[4] = {'R', 'I', 'F', 'F'};
  uint32_t size = 36;
  char wave[8] = {'W', 'A', 'V', 'E', 'f', 'm', 't', ' '};
  uint32_t formatSize = 16;
  uint16_t format = 1, channels = 1;
  uint32_t rate = kRate, bytesPerSecond = kRate * 2;
  uint16_t blockAlign = 2, bits = 16;
  char data[4] = {'d', 'a', 't', 'a'};
  uint32_t dataSize = 0;
};
static_assert(sizeof(WavHeader) == 44);

float decibels(float amplitude) { return 20 * log10f(std::max(amplitude, 1.0f) / 32768.0f); }

// Loudness of 24 tones from 100 Hz to 7 kHz, evenly spaced for the ear.
void bandsOf(const int16_t *samples, uint8_t *out) {
  static float window[kBlock];
  static float factor[kBands];
  if (window[kBlock / 2] == 0) {
    for (int i = 0; i < kBlock; i++) window[i] = 0.5f - 0.5f * cosf(TWO_PI * i / (kBlock - 1));
    for (int b = 0; b < kBands; b++) factor[b] = 2 * cosf(TWO_PI * 100 * powf(70, b / (kBands - 1.0f)) / kRate);
  }
  for (int b = 0; b < kBands; b++) {
    float s1 = 0, s2 = 0;
    for (int i = 0; i < kBlock; i++) {
      const float s0 = samples[i] * window[i] + factor[b] * s1 - s2;
      s2 = s1;
      s1 = s0;
    }
    const float power = std::max(0.0f, s1 * s1 + s2 * s2 - factor[b] * s1 * s2);
    out[b] = constrain((decibels(sqrtf(power) * 4 / kBlock) + 85) * 3.6f, 0.0f, 255.0f);
  }
}

i2s_chan_handle_t openMicrophone() {
  i2s_chan_handle_t channel = nullptr;
  i2s_chan_config_t base = I2S_CHANNEL_DEFAULT_CONFIG(I2S_NUM_0, I2S_ROLE_MASTER);  // The only port that knows PDM.
  if (i2s_new_channel(&base, nullptr, &channel) != ESP_OK) return nullptr;
  i2s_pdm_rx_config_t cfg = {
      .clk_cfg = I2S_PDM_RX_CLK_DEFAULT_CONFIG(kRate),
      .slot_cfg = I2S_PDM_RX_SLOT_DEFAULT_CONFIG(I2S_DATA_BIT_WIDTH_16BIT, I2S_SLOT_MODE_MONO),
      .gpio_cfg = {.clk = board::kMicClock, .din = board::kMicData, .invert_flags = {.clk_inv = false}},
  };
  if (i2s_channel_init_pdm_rx_mode(channel, &cfg) != ESP_OK || i2s_channel_enable(channel) != ESP_OK) {
    i2s_del_channel(channel);
    return nullptr;
  }
  return channel;
}

void finishHeader(File &file, WavHeader &header) {
  header.size = 36 + header.dataSize;
  file.seek(0);
  file.write(reinterpret_cast<const uint8_t *>(&header), sizeof(header));
}

void listen() {
  const bool record = recording;
  File file;
  String path;
  WavHeader header;
  if (record) {
    bus::Guard guard;
    path = storage::newFile("rec", "wav");
    file = storage::card().open(path, FILE_WRITE);
    if (file) file.write(reinterpret_cast<const uint8_t *>(&header), sizeof(header));
  }
  // First the signs, then the microphone.
  led::setAlert(true);
  screen::setActivity(record ? screen::Activity::kRecord : screen::Activity::kMic);
  const uint32_t pictures = screen::frames(), signsAt = millis();
  bool visible = false;
  while (!visible && listening && millis() - signsAt < 1500) {
    delay(10);
    visible = led::alertShown() && screen::frames() - pictures >= 2;
  }
  i2s_chan_handle_t channel = visible ? openMicrophone() : nullptr;
  static int16_t samples[kBlock];
  std::vector<int16_t> pending;  // Writing the card in larger pieces.
  float offset = 0, loudest = 0;
  uint32_t reportAt = millis();
  const uint32_t startedAt = millis();
  int skip = 16;  // The microphone needs half a second to settle around its zero line.
  uint32_t savedAt = startedAt;
  bool failed = (listening && !channel) || (record && !file);
  if (!channel) listening = false;
  while (!failed && listening && millis() - startedAt < kMaxRecordMs) {
    size_t got = 0;
    if (i2s_channel_read(channel, samples, sizeof(samples), &got, 200) != ESP_OK || got != sizeof(samples)) continue;
    if (skip > 0) {
      float mean = 0;
      for (int16_t s : samples) mean += s;
      offset = mean / kBlock;
      skip--;
      continue;
    }
    float sum = 0;
    for (int16_t &s : samples) {
      offset += (s - offset) * 0.002f;
      s = constrain(static_cast<int>((s - offset) * 4), -32768, 32767);  // The raw level is low.
      sum += static_cast<float>(s) * s;
    }
    loudest = std::max(loudest, sqrtf(sum / kBlock));
    if (record) {
      pending.insert(pending.end(), samples, samples + kBlock);
      if (pending.size() >= 8 * kBlock) {
        bus::Guard guard;
        const size_t bytes = pending.size() * 2;
        failed = file.write(reinterpret_cast<const uint8_t *>(pending.data()), bytes) != bytes;
        header.dataSize += bytes;
        pending.clear();
        if (millis() - savedAt > 5000) {  // A flat battery may cost the last seconds, not the recording.
          savedAt = millis();
          finishHeader(file, header);
          file.seek(0, SeekEnd);
          file.flush();
        }
      }
    }
    if (millis() - reportAt >= 80) {
      reportAt = millis();
      uint8_t bands[kBands];
      bandsOf(samples, bands);
      screen::setBars(record ? screen::Activity::kRecord : screen::Activity::kMic, bands, kBands);
      JsonDocument doc;
      doc["t"] = "mic.level";
      doc["db"] = roundf(decibels(loudest) * 10) / 10;
      auto out = doc["bands"].to<JsonArray>();
      for (uint8_t b : bands) out.add(b);
      ble_link::send(doc);
      loudest = 0;
    }
  }
  if (channel) {
    i2s_channel_disable(channel);
    i2s_del_channel(channel);
  }
  if (file) {
    bus::Guard guard;
    finishHeader(file, header);
    file.close();
  }
  led::setAlert(false);
  screen::clearActivity(record ? screen::Activity::kRecord : screen::Activity::kMic);
  JsonDocument doc;
  doc["t"] = "mic.idle";
  if (record) doc["file"] = path;
  if (failed) doc["error"] = true;
  ble_link::send(doc);
}

// Speaker

struct Sound {
  String file;  // Empty: tones.
  std::vector<std::pair<uint16_t, uint16_t>> tones;  // Hz (0: pause), ms
  int volume = 50;
  uint32_t number = 0;
};
QueueHandle_t sounds;
std::atomic<uint32_t> soundNumber{0};

struct Speaker {
  i2s_chan_handle_t channel = nullptr;
  explicit Speaker(uint32_t rate) {
    i2s_chan_config_t base = I2S_CHANNEL_DEFAULT_CONFIG(I2S_NUM_1, I2S_ROLE_MASTER);
    base.auto_clear = true;
    if (i2s_new_channel(&base, &channel, nullptr) != ESP_OK) return;
    i2s_std_config_t cfg = {
        .clk_cfg = I2S_STD_CLK_DEFAULT_CONFIG(rate),
        .slot_cfg = I2S_STD_PHILIPS_SLOT_DEFAULT_CONFIG(I2S_DATA_BIT_WIDTH_16BIT, I2S_SLOT_MODE_STEREO),
        .gpio_cfg = {.mclk = I2S_GPIO_UNUSED, .bclk = board::kSpeakerBclk, .ws = board::kSpeakerWs,
                     .dout = board::kSpeakerData, .din = I2S_GPIO_UNUSED, .invert_flags = {}},
    };
    if (i2s_channel_init_std_mode(channel, &cfg) != ESP_OK || i2s_channel_enable(channel) != ESP_OK) {
      i2s_del_channel(channel);
      channel = nullptr;
    }
  }
  ~Speaker() {
    if (!channel) return;
    int16_t silence[512] = {};
    for (int i = 0; i < 6; i++) write(silence, 256);
    i2s_channel_disable(channel);
    i2s_del_channel(channel);
  }
  void write(const int16_t *stereo, size_t frames) {
    size_t done;
    if (channel) i2s_channel_write(channel, stereo, frames * 4, &done, 500);
  }
};

void playTones(const Sound &sound, uint32_t number) {
  constexpr int kToneRate = 22050;
  Speaker speaker(kToneRate);
  const float gain = 26000.0f * sound.volume * sound.volume / 10000.0f;
  float phase = 0;
  int16_t out[256 * 2];
  for (const auto &[hz, ms] : sound.tones) {
    const int total = kToneRate * ms / 1000, fade = std::min(total / 2, kToneRate / 100);  // No clicks.
    for (int i = 0; i < total && soundNumber == number;) {
      int n = 0;
      for (; n < 256 && i < total; n++, i++) {
        const float edge = std::min({1.0f, static_cast<float>(i) / fade, static_cast<float>(total - i) / fade});
        phase += TWO_PI * hz / kToneRate;
        if (phase > TWO_PI) phase -= TWO_PI;
        out[n * 2] = out[n * 2 + 1] = hz ? sinf(phase) * gain * edge : 0;
      }
      speaker.write(out, n);
    }
  }
}

bool playFile(const Sound &sound, uint32_t number) {
  File file;
  uint16_t channels = 0, bits = 0;
  uint32_t rate = 0, left = 0;
  {
    bus::Guard guard;
    file = storage::card().open(sound.file);
    char id[4];
    uint32_t size = 0;
    if (!file || file.readBytes(id, 4) != 4 || memcmp(id, "RIFF", 4) || !file.seek(12)) return false;
    while (file.readBytes(id, 4) == 4 && file.read(reinterpret_cast<uint8_t *>(&size), 4) == 4) {
      const uint32_t start = file.position();
      const uint32_t rest = file.size() - start;
      if (!memcmp(id, "fmt ", 4)) {
        uint8_t format[16];
        if (file.read(format, 16) != 16 || (format[0] | format[1] << 8) != 1) return false;
        channels = format[2];
        rate = format[4] | format[5] << 8 | format[6] << 16;
        bits = format[14];
      } else if (!memcmp(id, "data", 4)) {
        left = std::min(size, rest);
        break;
      }
      if (size >= rest) return false;
      if (!file.seek(start + size + size % 2)) return false;
    }
  }
  if (bits != 16 || channels < 1 || channels > 2 || rate < 8000 || rate > 48000 || !left) return false;
  Speaker speaker(rate);
  const int gain = 256 * sound.volume * sound.volume / 10000;
  std::vector<int16_t> in(2048), out(4096);
  while (left && soundNumber == number) {
    size_t n;
    {
      bus::Guard guard;
      n = file.read(reinterpret_cast<uint8_t *>(in.data()), std::min<uint32_t>(left, in.size() * 2)) / 2;
    }
    if (!n) break;
    left -= std::min<uint32_t>(left, n * 2);
    const size_t frames = n / channels;
    for (size_t i = 0; i < frames; i++)
      for (int side = 0; side < 2; side++) out[i * 2 + side] = in[i * channels + (channels == 2 ? side : 0)] * gain / 256;
    speaker.write(out.data(), frames);
  }
  return true;
}

void runSounds(void *) {
  Sound *next;
  for (;;) {
    xQueueReceive(sounds, &next, portMAX_DELAY);
    std::unique_ptr<Sound> sound(next);
    const uint32_t number = sound->number;
    if (uxQueueMessagesWaiting(sounds)) continue;  // Already replaced by a newer one.
    screen::setActivity(screen::Activity::kSound, sound->file.substring(sound->file.lastIndexOf('/') + 1).c_str());
    bool ok = true;
    if (sound->file.length()) ok = playFile(*sound, number);
    else playTones(*sound, number);
    screen::clearActivity(screen::Activity::kSound);
    JsonDocument doc;
    doc["t"] = "sound.idle";
    if (!ok) doc["error"] = true;
    ble_link::send(doc);
  }
}
}  // namespace

void begin() {
  sounds = xQueueCreate(4, sizeof(Sound *));
  xTaskCreatePinnedToCore(runSounds, "sound", 6144, nullptr, 3, nullptr, 1);
  xTaskCreatePinnedToCore([](void *) {
    for (;;) {
      ulTaskNotifyTake(pdTRUE, portMAX_DELAY);
      if (!listening) continue;
      micBusy = true;
      listen();
      listening = false;
      micBusy = false;
    }
  }, "microphone", 8192, nullptr, 3, &micTask, 1);
}

const char *microphone(JsonObjectConst in) {
  if (!(in["on"] | true)) return stopMicrophone(), nullptr;
  if (listening || micBusy) return "busy";
  const bool record = in["rec"] | false;
  if (record && !storage::mount()) return "no_card";
  recording = record;
  listening = true;
  xTaskNotifyGive(micTask);
  return nullptr;
}

void stopMicrophone() { listening = false; }

bool isRecording() { return recording && (listening || micBusy); }

void shutdown() {
  stopSound();
  stopMicrophone();
  const uint32_t startedAt = millis();
  while (micBusy && millis() - startedAt < 3000) delay(10);
}

const char *play(const String &type, JsonObjectConst in) {
  if (type == "sound.stop") return stopSound(), nullptr;
  auto sound = std::make_unique<Sound>();
  sound->volume = in["vol"] | 50;
  if (sound->volume < 0 || sound->volume > 100) return "bad_volume";
  if (type == "sound.play") {
    const char *path = in["path"] | "";
    if (!storage::validPath(path)) return "bad_path";
    if (!storage::mount()) return "no_card";
    sound->file = path;
  } else if (type == "sound.find") {
    for (int i = 0; i < 6; i++)
      for (int hz : {1175, 1568, 2093, 0, 0}) sound->tones.push_back({hz, 130});
  } else {
    uint32_t total = 0;
    for (JsonVariantConst v : in["tones"].as<JsonArrayConst>()) {
      const int hz = v[0] | -1, ms = v[1] | -1;
      if (hz < 0 || hz > 10000 || ms < 1 || (total += ms) > 30000 || sound->tones.size() >= 200) return "bad_tone";
      sound->tones.push_back({hz, ms});
    }
    if (sound->tones.empty()) return "bad_tone";
  }
  sound->number = ++soundNumber;
  Sound *next = sound.release();
  if (xQueueSend(sounds, &next, 0) == pdTRUE) return nullptr;
  delete next;
  return "busy";
}

void stopSound() { soundNumber++; }
}  // namespace audio
#endif
