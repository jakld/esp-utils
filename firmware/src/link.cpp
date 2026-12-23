#include "link.h"

namespace usb_link {
namespace {
Handler handler = nullptr;
void (*badLine)(const char *) = nullptr;
SemaphoreHandle_t txLock;
char *line;
size_t length = 0;
bool overflow = false;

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
}

void poll() {
  // Bounded per call so a flood of input cannot starve the button and the hold watchdog.
  for (int budget = 2048; budget > 0 && Serial.available() > 0; budget--) {
    const int c = Serial.read();
    if (c < 0) break;
    if (c == '\n') {
      dispatch();
      length = 0;
      overflow = false;
    } else if (c != '\r') {
      if (length < kMaxLine) line[length++] = static_cast<char>(c);
      else overflow = true;
    }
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
