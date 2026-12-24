#include "nfc.h"
#ifdef BOARD_T_EMBED
#include <Arduino.h>
#include <Wire.h>

#include <atomic>
#include <mutex>
#include <vector>

#include "board.h"
#include "bus.h"
#include "led.h"
#include "link.h"
#include "screen.h"

namespace nfc {
namespace {
using Bytes = std::vector<uint8_t>;
constexpr uint8_t kAddress = 0x24;
constexpr size_t kMaxNdef = 850;  // An NTAG216 holds 868 bytes with their frame.
constexpr uint32_t kTimeoutMs = 60000;

enum class Mode : uint8_t { kOff, kScan, kWrite, kEmulate };
bool found = false;
std::atomic<Mode> mode{Mode::kOff};
std::atomic<uint32_t> revision{0}, until{0};
std::mutex contentLock;
Bytes content;  // NDEF message to write or to show.
TaskHandle_t task = nullptr;

// PN532

bool ready(uint32_t timeoutMs) {
  const uint32_t startedAt = millis();
  do {
    {
      bus::Wires guard;
      if (Wire.requestFrom(kAddress, static_cast<uint8_t>(1)) == 1 && (Wire.read() & 1)) return true;
    }
    vTaskDelay(pdMS_TO_TICKS(2));
  } while (millis() - startedAt < timeoutMs);
  return false;
}

void cancel() {
  static const uint8_t kAck[] = {0x00, 0x00, 0xFF, 0x00, 0xFF, 0x00};
  bus::Wires guard;
  Wire.beginTransmission(kAddress);
  Wire.write(kAck, sizeof(kAck));
  Wire.endTransmission();
  delay(2);
}

// Returns false on a timeout or a broken frame. `out` starts behind the response code.
bool command(const Bytes &in, Bytes &out, uint32_t timeoutMs = 300) {
  Bytes frame = {0x00, 0x00, 0xFF, static_cast<uint8_t>(in.size() + 1), static_cast<uint8_t>(-(in.size() + 1)), 0xD4};
  uint8_t sum = 0xD4;
  for (uint8_t b : in) {
    frame.push_back(b);
    sum += b;
  }
  frame.push_back(-sum);
  frame.push_back(0);
  {
    bus::Wires guard;
    Wire.beginTransmission(kAddress);
    Wire.write(frame.data(), frame.size());
    if (Wire.endTransmission() != 0) return false;
  }
  if (!ready(30)) return false;
  static const uint8_t kAck[] = {0x00, 0x00, 0xFF, 0x00, 0xFF, 0x00};
  {
    bus::Wires guard;
    if (Wire.requestFrom(kAddress, static_cast<uint8_t>(7)) != 7) return false;
    Wire.read();
    for (uint8_t expected : kAck)
      if (Wire.read() != expected) return false;
  }
  if (!ready(timeoutMs)) {
    cancel();
    return false;
  }
  constexpr size_t kMost = 80;  // Status, frame and at most 64 bytes of data.
  size_t got;
  uint8_t raw[kMost];
  {
    bus::Wires guard;
    got = Wire.requestFrom(kAddress, static_cast<uint8_t>(kMost));
    for (size_t i = 0; i < got; i++) raw[i] = Wire.read();
  }
  if (got < 9 || raw[1] || raw[2] || raw[3] != 0xFF) return false;
  const uint8_t length = raw[4];
  if (static_cast<uint8_t>(length + raw[5]) || length < 2 || 6u + length > got || raw[6] != 0xD5 || raw[7] != in[0] + 1) return false;
  out.assign(raw + 8, raw + 6 + length);
  return true;
}

bool exchange(const Bytes &data, Bytes &out) {
  Bytes in = {0x40, 0x01};
  in.insert(in.end(), data.begin(), data.end());
  if (!command(in, out) || out.empty() || (out[0] & 0x3F)) return false;
  out.erase(out.begin());
  return true;
}

struct Tag {
  Bytes uid;
  uint16_t atqa = 0;
  uint8_t sak = 0;
};

bool find(Tag &tag) {
  Bytes out;
  if (!command({0x4A, 0x01, 0x00}, out, 250) || out.size() < 6 || out[0] != 1) return false;
  tag.atqa = out[2] << 8 | out[3];
  tag.sak = out[4];
  if (out.size() < 6u + out[5]) return false;
  tag.uid.assign(out.begin() + 6, out.begin() + 6 + out[5]);
  return true;
}

void letGo() {
  Bytes out;
  command({0x52, 0x00}, out);
}

// Type 2 tags: NTAG and Ultralight.

bool readPages(uint8_t page, Bytes &out) { return exchange({0x30, page}, out) && out.size() == 16; }

struct Memory {
  int capacity = 0;  // 0: not prepared for NDEF.
  bool writable = false;
  Bytes ndef;
};

bool readType2(Memory &memory) {
  Bytes pages;
  if (!readPages(0, pages)) return false;
  if (pages[12] != 0xE1) return true;
  memory.capacity = pages[14] * 8;
  memory.writable = (pages[15] & 0x0F) == 0 && pages[10] == 0 && pages[11] == 0;  // Lock bits
  Bytes data;
  size_t needed = 16;
  for (int page = 4; static_cast<int>(data.size()) < std::min<int>(memory.capacity, 1024) && data.size() < needed; page += 4) {
    if (!readPages(page, pages)) return data.size() > 0;
    data.insert(data.end(), pages.begin(), pages.end());
    for (size_t i = 0; i < data.size();) {
      const uint8_t type = data[i++];
      if (type == 0x00) continue;
      if (type == 0xFE || i >= data.size()) break;
      size_t length = data[i++];
      if (length == 0xFF) {
        if (i + 2 > data.size()) break;
        length = data[i] << 8 | data[i + 1];
        i += 2;
      }
      if (type == 0x03) {
        needed = i + length;
        if (data.size() >= needed) memory.ndef.assign(data.begin() + i, data.begin() + needed);
        break;
      }
      i += length;
    }
  }
  return true;
}

const char *writeType2(const Bytes &ndef) {
  Memory memory;
  if (!readType2(memory)) return "lost";
  if (!memory.capacity) return "not_ndef";
  if (!memory.writable) return "protected";
  Bytes data = {0x03};
  if (ndef.size() < 255) {
    data.push_back(ndef.size());
  } else {
    data.insert(data.end(), {0xFF, static_cast<uint8_t>(ndef.size() >> 8), static_cast<uint8_t>(ndef.size())});
  }
  data.insert(data.end(), ndef.begin(), ndef.end());
  data.push_back(0xFE);
  if (static_cast<int>(data.size()) > memory.capacity + 1) return "too_long";
  if (static_cast<int>(data.size()) > memory.capacity) data.pop_back();
  while (data.size() % 4) data.push_back(0);
  Bytes out;
  for (size_t i = 0; i < data.size(); i += 4)
    if (!exchange({0xA2, static_cast<uint8_t>(4 + i / 4), data[i], data[i + 1], data[i + 2], data[i + 3]}, out)) return "lost";
  Memory after;
  if (!readType2(after) || after.ndef != ndef) return "not_written";
  return nullptr;
}

// Type 4 tags: a small file system. Phones and cards also answer like this, only without the NDEF application.

bool apdu(const Bytes &data, Bytes &out) {
  if (!exchange(data, out) || out.size() < 2 || out[out.size() - 2] != 0x90 || out.back() != 0) return false;
  out.resize(out.size() - 2);
  return true;
}

void readType4(Memory &memory) {
  Bytes out;
  if (!apdu({0x00, 0xA4, 0x04, 0x00, 0x07, 0xD2, 0x76, 0x00, 0x00, 0x85, 0x01, 0x01, 0x00}, out)) return;
  if (!apdu({0x00, 0xA4, 0x00, 0x0C, 0x02, 0xE1, 0x03}, out) || !apdu({0x00, 0xB0, 0x00, 0x00, 0x0F}, out) || out.size() < 15) return;
  const uint8_t high = out[9], low = out[10];
  memory.capacity = out[11] << 8 | out[12];
  if (!apdu({0x00, 0xA4, 0x00, 0x0C, 0x02, high, low}, out) || !apdu({0x00, 0xB0, 0x00, 0x00, 0x02}, out) || out.size() < 2) return;
  const size_t length = std::min<size_t>(out[0] << 8 | out[1], 1024);
  while (memory.ndef.size() < length) {
    const size_t at = 2 + memory.ndef.size();
    const uint8_t part = std::min<size_t>(48, length - memory.ndef.size());
    if (!apdu({0x00, 0xB0, static_cast<uint8_t>(at >> 8), static_cast<uint8_t>(at), part}, out) || out.empty()) return;
    memory.ndef.insert(memory.ndef.end(), out.begin(), out.end());
  }
}

String hex(const Bytes &data) {
  String out;
  char two[3];
  for (uint8_t b : data) {
    snprintf(two, sizeof(two), "%02X", b);
    out += two;
  }
  return out;
}

void reportTag(const Tag &tag) {
  Memory memory;
  const char *type = "unknown";
  if (tag.sak == 0x00) {
    type = "type2";
    readType2(memory);
  } else if (tag.sak == 0x08 || tag.sak == 0x18 || tag.sak == 0x09) {
    type = "classic";
  } else if (tag.sak & 0x20) {
    type = "type4";
    readType4(memory);
  }
  JsonDocument doc;
  doc["t"] = "nfc.tag";
  doc["uid"] = hex(tag.uid);
  doc["sak"] = tag.sak;
  doc["atqa"] = tag.atqa;
  doc["type"] = type;
  doc["size"] = memory.capacity;
  doc["writable"] = memory.writable;
  if (!memory.ndef.empty()) doc["ndef"] = hex(memory.ndef);
  led::confirm();
  ble_link::send(doc);
}

bool active(uint32_t started) { return revision == started && static_cast<int32_t>(millis() - until) < 0; }

void runReader(bool writing, uint32_t started) {
  screen::setActivity(screen::Activity::kNfc);
  Bytes last;
  uint32_t lastAt = 0;
  while (active(started)) {
    Tag tag;
    if (find(tag)) {
      if (writing) {
        const char *error = "wrong_type";
        if (tag.sak == 0x00) {
          Bytes copy;
          {
            std::lock_guard<std::mutex> guard(contentLock);
            copy = content;
          }
          error = writeType2(copy);
        }
        letGo();
        // Moved away too early is no reason to give up.
        if (!error || strcmp(error, "lost")) {
          JsonDocument doc;
          doc["t"] = "nfc.written";
          doc["ok"] = !error;
          if (error) doc["code"] = error;
          if (!error) led::confirm();
          ble_link::send(doc);
          return;
        }
      } else {
        if (tag.uid != last || millis() - lastAt > 1500) reportTag(tag);
        last = tag.uid;
        lastAt = millis();
        letGo();
      }
    }
    vTaskDelay(pdMS_TO_TICKS(120));
  }
}

// Acts as a type 4 tag with one read-only NDEF file.
void runEmulation(uint32_t started) {
  screen::setActivity(screen::Activity::kNfcEmulate);
  Bytes file;
  {
    std::lock_guard<std::mutex> guard(contentLock);
    file = {static_cast<uint8_t>(content.size() >> 8), static_cast<uint8_t>(content.size())};
    file.insert(file.end(), content.begin(), content.end());
  }
  const uint8_t sizeHigh = (kMaxNdef + 2) >> 8, sizeLow = (kMaxNdef + 2) & 0xFF;
  const Bytes capabilities = {0x00, 0x0F, 0x20, 0x00, 0x3B, 0x00, 0x34, 0x04, 0x06, 0xE1, 0x04, sizeHigh, sizeLow, 0x00, 0xFF};
  Bytes out;
  command({0x12, 0x34}, out);  // Act as an ISO 14443-4 card.
  while (active(started)) {
    Bytes init = {0x8C, 0x05, 0x04, 0x00, 0x12, 0x34, 0x56, 0x20};
    init.resize(init.size() + 18 + 10 + 2);  // No FeliCa, no NFC-DEP, no extra bytes.
    if (!command(init, out, 1000)) continue;
    const Bytes *selected = nullptr;
    while (active(started)) {
      if (!command({0x86}, out, 1000) || out.empty() || (out[0] & 0x3F)) break;  // Reader is gone.
      const Bytes in(out.begin() + 1, out.end());
      Bytes answer;
      if (in.size() < 4) {
        answer = {0x67, 0x00};
      } else if (in[1] == 0xA4) {
        static const uint8_t kApplication[] = {0xD2, 0x76, 0x00, 0x00, 0x85, 0x01, 0x01};
        const bool application = in[2] == 0x04 && in.size() >= 12 && in[4] == 7 && !memcmp(&in[5], kApplication, 7);
        const bool isFile = in[2] == 0x00 && in.size() >= 7 && in[5] == 0xE1 && (in[6] == 0x03 || in[6] == 0x04);
        if (isFile) selected = in[6] == 0x03 ? &capabilities : &file;
        answer = application || isFile ? Bytes{0x90, 0x00} : Bytes{0x6A, 0x82};
      } else if (in[1] == 0xB0 && in.size() >= 5 && selected) {
        const size_t from = in[2] << 8 | in[3];
        const size_t length = std::min<size_t>(in[4] ? in[4] : 256, 59);
        if (from > selected->size()) {
          answer = {0x6B, 0x00};
        } else {
          answer.assign(selected->begin() + from, selected->begin() + std::min(selected->size(), from + length));
          answer.insert(answer.end(), {0x90, 0x00});
        }
        if (selected == &file && from + length >= file.size()) {
          led::confirm();
          JsonDocument doc;
          doc["t"] = "nfc.read";
          ble_link::send(doc);
        }
      } else {
        answer = {0x6D, 0x00};
      }
      Bytes reply = {0x8E};
      reply.insert(reply.end(), answer.begin(), answer.end());
      if (!command(reply, out, 500) || out.empty() || (out[0] & 0x3F)) break;
    }
  }
  cancel();
}

bool wake() {
  digitalWrite(board::kNfcReset, HIGH);
  delay(15);
  Bytes out;
  for (int i = 0; i < 3; i++) {
    if (command({0x14, 0x01, 0x14, 0x01}, out)) {  // Normal mode
      command({0x32, 0x05, 0xFF, 0x01, 0x04}, out);  // Few attempts, so that a search ends by itself.
      return true;
    }
    delay(20);
  }
  return false;
}

void run(void *) {
  for (;;) {
    ulTaskNotifyTake(pdTRUE, portMAX_DELAY);
    while (mode != Mode::kOff) {
      const Mode now = mode;
      const uint32_t started = revision;
      if (wake()) {
        if (now == Mode::kEmulate) runEmulation(started);
        else runReader(now == Mode::kWrite, started);
      }
      digitalWrite(board::kNfcReset, LOW);  // The field needs 100 mA.
      screen::clearActivity(now == Mode::kEmulate ? screen::Activity::kNfcEmulate : screen::Activity::kNfc);
      if (revision == started) {
        mode = Mode::kOff;
        JsonDocument doc;
        doc["t"] = "nfc.idle";
        ble_link::send(doc);
      }
    }
  }
}

const char *order(Mode next, uint32_t ms) {
  if (!found) return "no_chip";
  until = millis() + ms;
  mode = next;
  revision++;
  xTaskNotifyGive(task);
  return nullptr;
}

const char *takeContent(JsonObjectConst in) {
  const char *text = in["ndef"] | "";
  const size_t length = strlen(text);
  if (!length || length % 2 || strspn(text, "0123456789abcdefABCDEF") != length) return "bad_data";
  if (length / 2 > kMaxNdef) return "too_long";
  std::lock_guard<std::mutex> guard(contentLock);
  content.clear();
  for (size_t i = 0; i < length; i += 2) {
    const char two[3] = {text[i], text[i + 1], 0};
    content.push_back(strtoul(two, nullptr, 16));
  }
  return nullptr;
}
}  // namespace

void begin() {
  pinMode(board::kNfcReset, OUTPUT);
  digitalWrite(board::kNfcReset, HIGH);
  delay(15);
  Bytes out;
  for (int i = 0; i < 3 && !found; i++) found = command({0x02}, out) && !out.empty() && out[0] == 0x32;
  digitalWrite(board::kNfcReset, LOW);
  if (found) xTaskCreatePinnedToCore(run, "nfc", 8192, nullptr, 2, &task, 1);
}
bool present() { return found; }

const char *scan(JsonObjectConst in) {
  if (!(in["on"] | true)) return stop(), nullptr;
  return order(Mode::kScan, kTimeoutMs);
}
const char *write(JsonObjectConst in) {
  if (const char *error = takeContent(in)) return error;
  return order(Mode::kWrite, kTimeoutMs);
}
const char *emulate(JsonObjectConst in) {
  if (!(in["on"] | true)) return stop(), nullptr;
  if (const char *error = takeContent(in)) return error;
  return order(Mode::kEmulate, 10 * kTimeoutMs);
}
void stop() {
  if (mode == Mode::kOff) return;
  mode = Mode::kOff;
  revision++;
}
}  // namespace nfc
#endif
