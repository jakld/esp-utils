#include "link.h"

#include <hal/usb_serial_jtag_ll.h>

namespace usb_link {
namespace {
Handler handler = nullptr;
void (*badLine)(const char *) = nullptr;
SemaphoreHandle_t txLock;
char *line;
size_t length = 0;
bool overflow = false;
constexpr uint32_t kLineTimeoutMs = 300;

void dispatch() {
  if (overflow) return badLine("too_long");
  if (length == 0) return;
  JsonDocument doc;
  const auto err = deserializeJson(doc, static_cast<const char *>(line), length, DeserializationOption::NestingLimit(8));
  if (err || !doc.is<JsonObject>() || !doc["t"].is<const char *>()) return badLine("bad_json");
  handler(doc);
}
}  // namespace

void begin(Handler onMessage, void (*onBadLine)(const char *)) {
  handler = onMessage;
  badLine = onBadLine;
  txLock = xSemaphoreCreateMutex();
  line = static_cast<char *>(malloc(kMaxLine));
  Serial.setRxBufferSize(kMaxLine + 4096);
  Serial.setTxBufferSize(8192);
  Serial.setTxTimeoutMs(30);  // Never stall the button because nobody reads the port.
  Serial.begin(115200);
  // begin() forgets a packet that arrived while the chip was starting, but leaves it in the hardware buffer.
  // No further packet would ever be accepted then, so the buffer has to be emptied here.
  uint8_t stale[64];
  noInterrupts();
  usb_serial_jtag_ll_read_rxfifo(stale, sizeof(stale));
  interrupts();
}

void poll() {
  // Bounded per call so a flood of input cannot starve the button and the hold watchdog.
  static uint32_t lastByteAt = 0;
  static uint8_t chunk[256];
  for (int budget = 16; budget > 0; budget--) {
    const size_t n = Serial.read(chunk, sizeof(chunk));
    if (n == 0 || n > sizeof(chunk)) break;
    for (size_t i = 0; i < n; i++) {
      const char c = static_cast<char>(chunk[i]);
      if (c == '\n') {
        dispatch();
        length = 0;
        overflow = false;
      } else if (c != '\r') {
        if (length < kMaxLine) line[length++] = c;
        else overflow = true;
      }
    }
    lastByteAt = millis();  // Handling a message may have taken long, that is not the sender's fault.
  }
  // The driver drops bytes when its buffer is full, also a line end. Without this the next message would be lost too.
  if ((length > 0 || overflow) && millis() - lastByteAt > kLineTimeoutMs) {
    badLine(overflow ? "too_long" : "bad_json");
    length = 0;
    overflow = false;
  }
}

void send(const JsonDocument &doc) {
  String out;
  serializeJson(doc, out);
  out += '\n';
  xSemaphoreTake(txLock, portMAX_DELAY);
  Serial.write(reinterpret_cast<const uint8_t *>(out.c_str()), out.length());
  xSemaphoreGive(txLock);
}

void ack(int id) {
  if (id < 0) return;
  JsonDocument doc;
  doc["t"] = "ack";
  doc["id"] = id;
  send(doc);
}

void error(int id, const char *code) {
  JsonDocument doc;
  doc["t"] = "err";
  if (id >= 0) doc["id"] = id;
  doc["code"] = code;
  send(doc);
}
}  // namespace usb_link
