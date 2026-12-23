#pragma once
#include <Arduino.h>
#include <ArduinoJson.h>

// Line-delimited JSON over Bluetooth LE. See docs/PROTOCOL.md.
// Only bonded phones get through, and bonding needs someone who can touch the device: it is refused
// unless openPairing() was called. Without that, anyone nearby could type on the computer it is plugged into.
namespace ble_link {
constexpr int kProtocolVersion = 2;
constexpr size_t kMaxLine = 12 * 1024;

using Handler = void (*)(JsonDocument &doc);

// All callbacks run in poll().
void begin(Handler onMessage, void (*onBadLine)(const char *code), void (*onConnection)(bool connected));
void poll();
void send(const JsonDocument &doc);  // Thread-safe. Dropped while nobody is connected.
void ack(int id);
void error(int id, const char *code);

void openPairing();
bool pairingOpen();
bool hasBonds();
void forgetAll();  // Removes every known phone and ends the connection.
void disconnect();  // Tells the other side right away, instead of leaving it to a timeout.
}  // namespace ble_link
