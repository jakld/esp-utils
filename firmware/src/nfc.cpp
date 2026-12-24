#include "nfc.h"
#ifdef BOARD_T_EMBED
#include <Arduino.h>
#include <Wire.h>

#include <algorithm>
#include <atomic>
#include <mutex>
#include <vector>

#include "board.h"
#include "bus.h"
#include "led.h"
#include "link.h"
#include "screen.h"
#include "usb_role.h"
#ifdef DEV_SERIAL
#include <hal/usb_serial_jtag_ll.h>
#endif

namespace nfc {
namespace {
using Bytes = std::vector<uint8_t>;
constexpr uint8_t kAddress = 0x24;
constexpr size_t kMaxNdef = 850;  // An NTAG216 holds 868 bytes with their frame.
constexpr uint32_t kTimeoutMs = 60000;
constexpr int kMostFailures = 6;

enum class Mode : uint8_t { kOff, kScan, kWrite, kEmulate };
bool found = false;
std::atomic<Mode> mode{Mode::kOff};
std::atomic<uint32_t> revision{0}, until{0};
std::mutex contentLock;
Bytes content;  // NDEF message to write or to show.
TaskHandle_t task = nullptr;

String hex(const Bytes &data) {
  String out;
  char two[3];
  for (uint8_t b : data) {
    snprintf(two, sizeof(two), "%02X", b);
    out += two;
  }
  return out;
}

// Test builds only: what happens on the air, over USB. Lines nobody reads are dropped.
void trace(const char *what, const Bytes &data = {}) {
#ifdef DEV_SERIAL
  if (usb_role::isInput()) return;
  const String line = String(millis()) + " nfc " + what + " " + hex(data) + "\n";
  for (size_t at = 0; at < line.length();) {
    const uint32_t startedAt = millis();
    while (!usb_serial_jtag_ll_txfifo_writable())
      if (millis() - startedAt > 3) return;
    at += usb_serial_jtag_ll_write_txfifo(reinterpret_cast<const uint8_t *>(line.c_str()) + at, line.length() - at);
    usb_serial_jtag_ll_txfifo_flush();
  }
#endif
}

// The same for a conversation with a phone, which goes on too fast for writing it down at once.
#ifdef DEV_SERIAL
std::vector<std::pair<String, Bytes>> notes;
#endif
void note(const char *what, const Bytes &data = {}) {
#ifdef DEV_SERIAL
  if (notes.size() < 60) notes.push_back({String(micros() / 1000.0f, 1) + " " + what, data});
#endif
}
void showNotes() {
#ifdef DEV_SERIAL
  for (const auto &[what, data] : notes) trace(what.c_str(), data);
  notes.clear();
#endif
}

// PN532

SemaphoreHandle_t rang;
void IRAM_ATTR onRing() {
  BaseType_t woken = pdFALSE;
  xSemaphoreGiveFromISR(rang, &woken);
  portYIELD_FROM_ISR(woken);
}

bool asks() {
  bus::Wires guard;
  return Wire.requestFrom(kAddress, static_cast<uint8_t>(1)) == 1 && (Wire.read() & 1);
}

// The chip pulls its line down once it has something. Asking over the bus all the time would keep waking it up while it
// waits for a phone, so that is only the last resort. A phone gives up after 5 ms, so this must not oversleep either.
bool ready(uint32_t timeoutMs) {
  const uint32_t startedAt = millis();
  do {
    if (digitalRead(board::kNfcIrq) == LOW) return asks() || (delay(1), asks());
    xSemaphoreTake(rang, pdMS_TO_TICKS(10));
  } while (millis() - startedAt < timeoutMs);
  const bool late = asks();
  if (late) trace("line did not say so");
  return late;
}

void cancel() {
  static const uint8_t kAck[] = {0x00, 0x00, 0xFF, 0x00, 0xFF, 0x00};
  bus::Wires guard;
  Wire.beginTransmission(kAddress);
  Wire.write(kAck, sizeof(kAck));
  Wire.endTransmission();
  delay(2);
}

// Returns false on a timeout or a broken frame. `out` starts behind the response code. If less than `most` bytes are
// expected, saying so saves time.
bool command(const Bytes &in, Bytes &out, uint32_t timeoutMs = 300, size_t most = 68) {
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
  constexpr size_t kFrame = 10;  // Ready, start, length, direction, code, checksum, end.
  size_t got;
  uint8_t raw[80];
  {
    bus::Wires guard;
    got = Wire.requestFrom(kAddress, static_cast<uint8_t>(std::min(most + kFrame, sizeof(raw))));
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
  if (!command(in, out) || out.empty() || (out[0] & 0x3F)) {
    trace("refused", data);
    trace("  status", out);
    return false;
  }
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
  trace("found", out);
  return true;
}

// A tag that refused something or was let go stays silent until it loses its power. So the field goes off for a moment.
void letGo() {
  Bytes out;
  command({0x52, 0x00}, out);
  command({0x32, 0x01, 0x00}, out);
  vTaskDelay(pdMS_TO_TICKS(8));
}

bool again(const Tag &tag) {
  letGo();
  Tag now;
  return find(now) && now.uid == tag.uid;
}

struct Memory {
  int capacity = 0;  // 0: cannot hold NDEF.
  bool writable = false;
  bool password = false;  // Writing needs one.
  Bytes ndef;
};

// Own content sits between a type byte with its length and an end mark, on type 2 tags and on MIFARE Classic.

Bytes wrap(const Bytes &ndef) {
  Bytes data = {0x03};
  if (ndef.size() < 255) {
    data.push_back(ndef.size());
  } else {
    data.insert(data.end(), {0xFF, static_cast<uint8_t>(ndef.size() >> 8), static_cast<uint8_t>(ndef.size())});
  }
  data.insert(data.end(), ndef.begin(), ndef.end());
  data.push_back(0xFE);
  return data;
}

// True once the content is found or there is none. Otherwise it needs more data.
bool unwrap(const Bytes &data, Bytes &ndef) {
  for (size_t i = 0; i < data.size();) {
    const uint8_t type = data[i++];
    if (type == 0x00) continue;
    if (type == 0xFE) return true;
    if (i >= data.size()) return false;
    size_t length = data[i++];
    if (length == 0xFF) {
      if (i + 2 > data.size()) return false;
      length = data[i] << 8 | data[i + 1];
      i += 2;
    }
    if (type == 0x03) {
      if (i + length > data.size()) return false;
      ndef.assign(data.begin() + i, data.begin() + i + length);
      return true;
    }
    i += length;
  }
  return false;
}

// Type 2 tags: NTAG and Ultralight.

bool readPages(uint8_t page, Bytes &out) { return exchange({0x30, page}, out) && out.size() == 16; }

bool writePage(uint8_t page, const uint8_t *four) {
  Bytes out;
  return exchange({0xA2, page, four[0], four[1], four[2], four[3]}, out);
}

bool readType2(const Tag &tag, Memory &memory) {
  Bytes pages;
  if (!readPages(0, pages)) return false;
  if (pages[12] != 0xE1) return true;
  memory.capacity = pages[14] * 8;
  memory.writable = (pages[15] & 0x0F) == 0 && pages[10] == 0 && pages[11] == 0;  // Lock bits
  Bytes data;
  for (int page = 4; static_cast<int>(data.size()) < std::min<int>(memory.capacity, 1024) && !unwrap(data, memory.ndef); page += 4) {
    if (!readPages(page, pages)) return !data.empty();
    data.insert(data.end(), pages.begin(), pages.end());
  }
  unwrap(data, memory.ndef);
  // NTAG21x: behind the content there are lock bits that end with BD, then the page from which a password is needed.
  const int locks = memory.capacity == 144 ? 40 : memory.capacity == 496 ? 130 : memory.capacity == 872 ? 226 : 0;
  if (locks) {
    if (!readPages(locks, pages)) return again(tag);
    memory.password = pages[3] == 0xBD && pages[7] < locks;
  }
  return true;
}

// The size mark of a tag that was never used, in steps of 8 bytes. It can only be written once, so nothing is guessed.
// 0: gone, or a kind this does not know.
uint8_t sizeOfBlank(const Tag &tag) {
  Bytes out;
  if (command({0x42, 0x60}, out) && out.size() == 9 && !(out[0] & 0x3F)) {
    trace("version", out);
    if (out[2] != 0x04) return 0;  // NXP
    switch (out[3] << 8 | out[7]) {
      case 0x040F: return 0x12;  // NTAG213
      case 0x0411: return 0x3E;  // NTAG215
      case 0x0413: return 0x6D;  // NTAG216
      case 0x030B: return 0x06;  // Ultralight EV1
      case 0x030E: return 0x10;
    }
    return 0;
  }
  // Older ones do not know the question. Only the Ultralight C has a page 40.
  if (!again(tag)) return 0;
  if (readPages(40, out)) return 0x12;
  return again(tag) && readPages(0, out) ? 0x06 : 0;
}

const char *writeType2(const Tag &tag, const Bytes &ndef) {
  Bytes pages;
  if (!readPages(0, pages)) return "lost";
  if (pages[12] != 0xE1) {
    if (pages[12] || pages[13] || pages[14] || pages[15]) return "not_ndef";
    const uint8_t size = sizeOfBlank(tag);
    if (!size) return again(tag) ? "not_ndef" : "lost";
    const uint8_t mark[] = {0xE1, 0x10, size, 0x00};
    if (!writePage(3, mark)) return "refused";
  }
  Memory memory;
  if (!readType2(tag, memory)) return "lost";
  if (!memory.capacity) return "not_ndef";
  if (!memory.writable) return "protected";
  Bytes data = wrap(ndef);
  if (static_cast<int>(data.size()) > memory.capacity + 1) return "too_long";
  if (static_cast<int>(data.size()) > memory.capacity) data.pop_back();
  while (data.size() % 4) data.push_back(0);
  if (!readPages(4, pages)) return "lost";
  const Bytes before = pages;
  for (size_t i = 0; i < data.size(); i += 4) {
    if (writePage(4 + i / 4, &data[i])) continue;
    // A refusal looks like a success to the chip, but the tag is silent after it. So look at what is there.
    if (!again(tag) || !readPages(4, pages)) return "lost";
    return pages == before && memcmp(pages.data(), data.data(), 4) ? "refused" : "not_written";
  }
  if (!again(tag)) return "lost";
  Memory after;
  if (!readType2(tag, after)) return "lost";
  return after.ndef == ndef ? nullptr : "not_written";
}

// MIFARE Classic 1K: 16 sectors, each behind keys. This only knows the published ones: the one of blank cards from the
// factory and the two that the NFC Forum's standard sets for cards with open content. No others are tried, and a card
// with anything else on it stays as it is.

constexpr uint8_t kFactoryKey[] = {0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF};
constexpr uint8_t kDirectoryKey[] = {0xA0, 0xA1, 0xA2, 0xA3, 0xA4, 0xA5};
constexpr uint8_t kContentKey[] = {0xD3, 0xF7, 0xD3, 0xF7, 0xD3, 0xF7};
// The directory in sector 0: all others hold NDEF.
constexpr uint8_t kDirectory[2][16] = {
    {0x14, 0x01, 0x03, 0xE1, 0x03, 0xE1, 0x03, 0xE1, 0x03, 0xE1, 0x03, 0xE1, 0x03, 0xE1, 0x03, 0xE1},
    {0x03, 0xE1, 0x03, 0xE1, 0x03, 0xE1, 0x03, 0xE1, 0x03, 0xE1, 0x03, 0xE1, 0x03, 0xE1, 0x03, 0xE1}};
// Last block of a sector: key A, access rights, key B.
constexpr uint8_t kDirectoryEnd[16] = {0xA0, 0xA1, 0xA2, 0xA3, 0xA4, 0xA5, 0x78, 0x77, 0x88, 0xC1, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF};
constexpr uint8_t kContentEnd[16] = {0xD3, 0xF7, 0xD3, 0xF7, 0xD3, 0xF7, 0x7F, 0x07, 0x88, 0x40, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF};
constexpr int kSectors = 16;

bool isClassic1k(const Tag &tag) { return tag.sak == 0x08 || tag.sak == 0x88; }

bool login(const Tag &tag, int sector, const uint8_t *key) {
  if (tag.uid.size() < 4) return false;
  Bytes in = {0x60, static_cast<uint8_t>(sector * 4)}, out;
  in.insert(in.end(), key, key + 6);
  in.insert(in.end(), tag.uid.end() - 4, tag.uid.end());
  return exchange(in, out);
}

bool readBlock(int block, Bytes &out) { return exchange({0x30, static_cast<uint8_t>(block)}, out) && out.size() == 16; }

bool writeBlock(int block, const uint8_t *data) {
  Bytes in = {0xA0, static_cast<uint8_t>(block)}, out;
  in.insert(in.end(), data, data + 16);
  return exchange(in, out);
}

bool isBlank(const Bytes &block) {
  return std::all_of(block.begin(), block.end(), [](uint8_t b) { return b == 0; });
}

// Sectors with open content, counted from sector 1. Needs the login to sector 0. Negative: gone.
int contentSectors() {
  Bytes one, two;
  if (!readBlock(1, one) || !readBlock(2, two)) return -1;
  one.insert(one.end(), two.begin(), two.end());
  int n = 0;
  while (n < kSectors - 1 && one[2 + 2 * n] == 0x03 && one[3 + 2 * n] == 0xE1) n++;
  return n;
}

bool readClassic(const Tag &tag, Memory &memory) {
  Bytes block;
  if (!login(tag, 0, kDirectoryKey)) {
    // From the factory? Writing looks at the rest of the card as well.
    if (!again(tag)) return false;
    if (!login(tag, 0, kFactoryKey)) return true;
    for (int b : {1, 2}) {
      if (!readBlock(b, block)) return false;
      if (!isBlank(block)) return true;
    }
    memory.capacity = (kSectors - 1) * 48;
    memory.writable = true;
    return true;
  }
  const int sectors = contentSectors();
  if (sectors <= 0) return sectors == 0;
  Bytes data;
  for (int s = 1; s <= sectors; s++) {
    if (!login(tag, s, kContentKey)) return s > 1;
    if (s == 1) {
      if (!readBlock(7, block)) return false;
      memory.capacity = sectors * 48;
      memory.writable = (block[9] & 3) == 0;
    }
    for (int b = 0; b < 3; b++) {
      if (!readBlock(s * 4 + b, block)) return false;
      data.insert(data.end(), block.begin(), block.end());
      if (unwrap(data, memory.ndef)) return true;
    }
  }
  return true;
}

// Turns a card from the factory into one for open content. Looks at all of it first, and can be repeated if it was
// interrupted: a sector that is done already is fine.
const char *prepareClassic(const Tag &tag) {
  Bytes block;
  bool done[kSectors] = {};
  if (!login(tag, 0, kFactoryKey)) return again(tag) ? "protected" : "lost";
  for (int b : {1, 2}) {
    if (!readBlock(b, block)) return "lost";
    if (!isBlank(block) && memcmp(block.data(), kDirectory[b - 1], 16)) return "not_empty";
  }
  for (int s = 1; s < kSectors; s++) {
    if (!login(tag, s, kFactoryKey)) {
      if (!again(tag)) return "lost";
      if (!login(tag, s, kContentKey)) return again(tag) ? "protected" : "lost";
      done[s] = true;
      continue;
    }
    for (int b = 0; b < 3; b++) {
      if (!readBlock(s * 4 + b, block)) return "lost";
      if (!isBlank(block)) return "not_empty";
    }
  }
  for (int s = 1; s < kSectors; s++) {
    if (done[s]) continue;
    if (!login(tag, s, kFactoryKey)) return "lost";
    if (!writeBlock(s * 4 + 3, kContentEnd)) return "refused";
  }
  if (!login(tag, 0, kFactoryKey)) return "lost";
  if (!writeBlock(1, kDirectory[0]) || !writeBlock(2, kDirectory[1]) || !writeBlock(3, kDirectoryEnd)) return "refused";
  return nullptr;
}

const char *writeClassic(const Tag &tag, const Bytes &ndef) {
  Bytes data = wrap(ndef);
  data.resize((data.size() + 15) / 16 * 16);
  if (data.size() > (kSectors - 1) * 48) return "too_long";
  if (!login(tag, 0, kDirectoryKey)) {
    if (!again(tag)) return "lost";
    if (const char *error = prepareClassic(tag)) return error;
    if (!again(tag) || !login(tag, 0, kDirectoryKey)) return "lost";
  }
  const int sectors = contentSectors();
  if (sectors < 0) return "lost";
  if (sectors == 0) return "not_empty";  // Used for something else.
  if (data.size() > sectors * 48u) return "too_long";
  for (size_t i = 0; i < data.size(); i += 16) {
    const int sector = 1 + i / 48, block = i / 16 % 3;
    if (block == 0 && !login(tag, sector, kContentKey)) return again(tag) ? "protected" : "lost";
    if (!writeBlock(sector * 4 + block, &data[i])) return "refused";
  }
  if (!again(tag)) return "lost";
  Memory after;
  if (!readClassic(tag, after)) return "lost";
  return after.ndef == ndef ? nullptr : "not_written";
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

void reportTag(const Tag &tag) {
  Memory memory;
  const char *type = "unknown";
  if (tag.sak == 0x00) {
    type = "type2";
    readType2(tag, memory);
  } else if (tag.sak == 0x08 || tag.sak == 0x18 || tag.sak == 0x09) {
    type = "classic";
    if (isClassic1k(tag)) readClassic(tag, memory);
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
  doc["writable"] = memory.writable && !memory.password;
  if (!memory.ndef.empty()) doc["ndef"] = hex(memory.ndef);
  led::confirm();
  ble_link::send(doc);
}

bool active(uint32_t started) { return revision == started && static_cast<int32_t>(millis() - until) < 0; }

void runReader(bool writing, uint32_t started) {
  screen::setActivity(screen::Activity::kNfc);
  Bytes last, copy;
  uint32_t lastAt = 0;
  int failures = 0;
  if (writing) {
    std::lock_guard<std::mutex> guard(contentLock);
    copy = content;
  }
  while (active(started)) {
    Tag tag;
    if (find(tag)) {
      if (writing) {
        const char *error = tag.sak == 0x00 ? writeType2(tag, copy) : isClassic1k(tag) ? writeClassic(tag, copy) : "wrong_type";
        trace(error ? error : "written");
        letGo();
        // Moved away too early is no reason to give up at once. But a tag that lies there and keeps failing deserves an answer.
        const auto is = [error](const char *code) { return error && !strcmp(error, code); };
        const bool refused = is("refused");
        if (!(refused || is("lost") || is("not_written")) || ++failures >= kMostFailures) {
          JsonDocument doc;
          doc["t"] = "nfc.written";
          doc["ok"] = !error;
          if (error) doc["code"] = refused ? "protected" : error;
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
    vTaskDelay(pdMS_TO_TICKS(100));
  }
}

// Acts as a type 4 tag with one read-only NDEF file.
class OwnTag {
 public:
  explicit OwnTag(const Bytes &message) {
    file_ = {static_cast<uint8_t>(message.size() >> 8), static_cast<uint8_t>(message.size())};
    file_.insert(file_.end(), message.begin(), message.end());
  }
  void restart() { selected_ = nullptr; }

  // `complete`: with this answer the reader has the whole content.
  Bytes answer(const Bytes &in, bool &complete) {
    static const uint8_t kApplication[] = {0xD2, 0x76, 0x00, 0x00, 0x85, 0x01, 0x01};
    complete = false;
    if (in.size() < 4) return {0x67, 0x00};
    if (in[1] == 0xA4) {
      const bool application = in[2] == 0x04 && in.size() >= 12 && in[4] == 7 && !memcmp(&in[5], kApplication, 7);
      const bool isFile = in[2] == 0x00 && in.size() >= 7 && in[5] == 0xE1 && (in[6] == 0x03 || in[6] == 0x04);
      if (isFile) selected_ = in[6] == 0x03 ? &capabilities_ : &file_;
      return application || isFile ? Bytes{0x90, 0x00} : Bytes{0x6A, 0x82};
    }
    if (in[1] != 0xB0 || in.size() < 5 || !selected_) return {0x6D, 0x00};
    const size_t from = in[2] << 8 | in[3], length = std::min<size_t>(in[4] ? in[4] : 256, 59);
    if (from > selected_->size()) return {0x6B, 0x00};
    Bytes out(selected_->begin() + from, selected_->begin() + std::min(selected_->size(), from + length));
    out.insert(out.end(), {0x90, 0x00});
    complete = selected_ == &file_ && from + length >= file_.size();
    return out;
  }

 private:
  static constexpr uint8_t kSizeHigh = (kMaxNdef + 2) >> 8, kSizeLow = (kMaxNdef + 2) & 0xFF;
  const Bytes capabilities_ = {0x00, 0x0F, 0x20, 0x00, 0x3B, 0x00, 0x34, 0x04, 0x06, 0xE1, 0x04, kSizeHigh, kSizeLow, 0x00, 0xFF};
  Bytes file_;
  const Bytes *selected_ = nullptr;
};

void reportRead() {
  led::confirm();
  JsonDocument doc;
  doc["t"] = "nfc.read";
  ble_link::send(doc);
}

// One conversation with a reader. The chip does the greeting and repeats what got lost.
void converse(OwnTag &tag, uint32_t started) {
  Bytes out;
  int broken = 0;
  tag.restart();
  while (active(started)) {
    if (!command({0x86}, out, 1500) || out.empty()) return note("silent");
    if (const uint8_t status = out[0] & 0x3F) {
      note("status", out);
      // Up to here a frame was only damaged, and the reader asks again. The rest means that it is gone.
      if (status > 0x05 || ++broken >= 8) return;
      continue;
    }
    const Bytes in(out.begin() + 1, out.end());
    bool complete;
    Bytes reply = tag.answer(in, complete);
    reply.insert(reply.begin(), 0x8E);
    const bool sent = command(reply, out, 500, 1);
    note("<", in);
    note(sent ? ">" : "> not sent", reply);
    if (!sent || out.empty()) return;
    if (out[0] & 0x3F) {
      if (++broken >= 8) return;
    } else if (complete) {
      reportRead();
    }
  }
}

void runEmulation(uint32_t started) {
  screen::setActivity(screen::Activity::kNfcEmulate);
  Bytes message;
  {
    std::lock_guard<std::mutex> guard(contentLock);
    message = content;
  }
  OwnTag tag(message);
  Bytes out;
  command({0x12, 0x34}, out);  // Act as an ISO 14443-4 card.
  while (active(started)) {
    Bytes init = {0x8C, 0x05, 0x04, 0x00, 0x12, 0x34, 0x56, 0x20};
    init.resize(init.size() + 18 + 10 + 2);  // No FeliCa, no NFC-DEP, no extra bytes.
    if (!command(init, out, 1000, 16)) continue;
    note("reader", out);
    converse(tag, started);
    showNotes();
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
  rang = xSemaphoreCreateBinary();
  pinMode(board::kNfcIrq, INPUT_PULLUP);
  attachInterrupt(board::kNfcIrq, onRing, FALLING);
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
