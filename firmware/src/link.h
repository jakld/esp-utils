#pragma once
#include <Arduino.h>
#include <ArduinoJson.h>

// Line-delimited JSON over the built-in USB serial port. See docs/PROTOCOL.md.
namespace usb_link {
constexpr int kProtocolVersion = 1;
constexpr size_t kMaxLine = 12 * 1024;

using Handler = void (*)(JsonDocument &doc);

void begin(Handler onMessage, void (*onBadLine)(const char *code));
void poll();
void send(const JsonDocument &doc);  // Thread-safe.
void ack(int id);
void error(int id, const char *code);
}  // namespace usb_link
