#include <Arduino.h>
#ifdef DEV_SERIAL
#include <hal/usb_serial_jtag_ll.h>
#endif

#include "board.h"
#include "extras.h"
#include "hid.h"
#include "identity.h"
#include "ir_rx.h"
#include "ir_signal.h"
#include "ir_tx.h"
#include "led.h"
#include "link.h"
#include "usb_role.h"
#include "wifi_scan.h"

namespace {
enum class Restart : uint8_t { kNone, kSerial, kInput };
Restart restart = Restart::kNone;
uint32_t restartAt = 0;
std::shared_ptr<const IrSignal> armed;  // What the button sends. Owned by the main loop.

void sendButton(bool down) {
  JsonDocument doc;
  doc["t"] = "button";
  doc["down"] = down;
  ble_link::send(doc);
}

void onButton(bool down) {
  // A new device: whoever holds it may connect a phone.
  if (down && !ble_link::hasBonds()) return ble_link::openPairing();
  sendButton(down);
  if (extras::onButton(down, armed != nullptr)) return;
  if (!down) ir_tx::release(ir_tx::Source::kButton);
  else if (armed) ir_tx::press(armed, ir_tx::Source::kButton, true);
}

void pollButton() {
  constexpr uint32_t kDebounceMs = 15;
  static bool stable = false, last = false;
  static uint32_t changedAt = 0;
  const bool raw = digitalRead(board::kButton) == LOW;
  if (raw != last) {
    last = raw;
    changedAt = millis();
  }
  if (raw != stable && millis() - changedAt >= kDebounceMs) {
    stable = raw;
    onButton(stable);
  }
}

#ifndef BOARD_T_EMBED
// Held since plugging in: another phone may connect. Held for much longer: all phones are forgotten.
void pollHeldAtStart() {
  constexpr uint32_t kForgetMs = 10000;
  static bool held = true;
  if (!held) return;
  if (digitalRead(board::kButton) != LOW) {
    held = false;
  } else if (millis() > kForgetMs) {
    held = false;
    ble_link::forgetAll();
    ble_link::openPairing();
    led::confirm();
  }
}
#endif

void sendInfo(int id) {
  JsonDocument doc;
  doc["t"] = "info";
  if (id >= 0) doc["id"] = id;
  doc["proto"] = ble_link::kProtocolVersion;
#ifdef IR_DRY_RUN
  doc["fw"] = FW_VERSION "-dry-run";
#else
  doc["fw"] = FW_VERSION;
#endif
  doc["board"] = board::kName;
  static const uint32_t boot = esp_random();  // Tells the app that the chip restarted and forgot the armed signal.
  doc["boot"] = boot;
  // Features check these, so an app update can cope with older firmware.
  for (const char *cap : {"button", "led", "ir.tx", "ir.learn", "hid", "auth", "wifi"}) doc["caps"].add(cap);
  led::describe(doc["led"].to<JsonObject>());
  hid::describe(doc["hid"].to<JsonObject>());
  doc["armed"] = armed != nullptr;
  extras::describe(doc.as<JsonObject>());
  ble_link::send(doc);
}

void sendHidState() {
  JsonDocument doc;
  doc["t"] = "hid.state";
  hid::describe(doc.as<JsonObject>());
  ble_link::send(doc);
}

void replyRaw(int id, const char *type, const std::vector<uint32_t> &raw) {
  JsonDocument doc;
  doc["t"] = type;
  if (id >= 0) doc["id"] = id;
  auto arr = doc["raw"].to<JsonArray>();
  for (uint32_t us : raw) arr.add(us);
  ble_link::send(doc);
}

// Signal from the message, or the armed one when it has none.
std::shared_ptr<const IrSignal> signalFor(JsonDocument &doc, const char *&error) {
  if (doc["sig"].isNull()) {
    error = armed ? nullptr : "not_armed";
    return armed;
  }
  return IrSignal::parse(doc["sig"], error);
}

void onMessage(JsonDocument &doc) {
  const String type = doc["t"].as<const char *>();
  const int id = doc["id"] | -1;
  const char *error = nullptr;

  if (type == "hello") return sendInfo(id);
  if (type == "auth") {
    JsonDocument reply;
    reply["t"] = "auth";
    if (id >= 0) reply["id"] = id;
    error = identity::prove(doc.as<JsonObjectConst>(), reply.as<JsonObject>());
    if (!error) return ble_link::send(reply);
  } else if (type == "led.set") {
    error = led::apply(doc.as<JsonObjectConst>());
  } else if (type == "ir.arm") {
    // A refused signal also disarms: the button must never send something other than what the app shows.
    armed = doc["sig"].isNull() ? nullptr : signalFor(doc, error);
    if (!armed && !error) error = "bad_signal";
    extras::setArmed(armed ? doc["name"] | "" : nullptr, doc["from"] | "", armed ? armed->tag : 0);
  } else if (type == "ir.disarm") {
    ir_tx::releaseAll();
    armed = nullptr;
    extras::setArmed(nullptr);
  } else if (type == "ir.send" || type == "ir.hold") {
    auto signal = signalFor(doc, error);
    if (signal && !ir_tx::press(signal, ir_tx::Source::kApp, type == "ir.hold")) error = "busy";
  } else if (type == "ir.keep") {
    return ir_tx::keepAlive();
  } else if (type == "ir.release") {
    ir_tx::release(ir_tx::Source::kApp);
  } else if (type == "ir.learn") {
    if (doc["on"] | true) {
      const int pin = doc["pin"] | static_cast<int>(board::kIrRx);
      const int timeout = doc["timeout"] | 20000;
      if (pin != board::kIrRx && pin != board::kIrRxAlt) error = "bad_pin";
      else if (timeout < 500 || timeout > 120000) error = "bad_timeout";
      else if (!ir_rx::start(static_cast<gpio_num_t>(pin), timeout)) error = "busy";
    } else {
      ir_rx::stop();
    }
  } else if (type == "hid.mode") {
    if (!doc["on"].is<bool>()) {
      error = "bad_mode";
    } else if (doc["on"].as<bool>() != usb_role::isInput()) {
      restart = doc["on"].as<bool>() ? Restart::kInput : Restart::kSerial;
      restartAt = millis() + 60;  // After the answer went out.
    } else {
      restart = Restart::kNone;
    }
  } else if (type == "hid.keys") {
    error = hid::keys(doc.as<JsonObjectConst>());
  } else if (type == "hid.mouse") {
    error = hid::mouse(doc.as<JsonObjectConst>());
  } else if (type == "hid.media") {
    error = hid::media(doc.as<JsonObjectConst>());
  } else if (type == "hid.type") {
    error = hid::type(doc.as<JsonObjectConst>());
  } else if (type == "hid.keep") {
    return hid::keepAlive();
  } else if (type == "hid.release") {
    hid::releaseAll();
  } else if (type == "wifi.scan") {
    error = wifi_scan::start(id);
    if (!error) return;  // Answered with the networks.
  } else if (type == "test.loopback") {
    if (auto signal = signalFor(doc, error)) {
      // On an unconnected pin, so nothing in the room reacts.
      return replyRaw(id, "test.loopback", ir_tx::loopback(*signal, board::kLoopback));
    }
  } else if (type == "test.receiver") {
    if (auto signal = signalFor(doc, error)) {
      if (!ir_rx::active()) error = "not_learning";
      else ir_tx::emulateReceiver(signal->frames[0].once, board::kIrRx);
    }
#ifdef DEV_SERIAL  // In a real build nobody may press the button from afar: it opens the pairing.
  } else if (type == "test.button") {
    onButton(doc["down"] | false);
#endif
  } else {
    bool replied = false;
    if (!extras::handle(type.c_str(), id, doc, error, replied)) error = "unknown_type";
    if (replied) return;
  }

  if (error) ble_link::error(id, error);
  else ble_link::ack(id);
}

void onBadLine(const char *code) { ble_link::error(-1, code); }

void onConnection(bool connected) {
  extras::onConnection(connected);
  if (connected) return sendInfo(-1);
  // The phone is gone: nothing it holds down may stay down.
  ir_tx::release(ir_tx::Source::kApp);
  ir_rx::stop();
  hid::releaseAll();
}

#ifdef DEV_SERIAL
// Test builds only: a "p" opens pairing without a finger on the button. Straight from the hardware buffer.
void pollDevSerial() {
  uint8_t data[64];
  if (!usb_serial_jtag_ll_rxfifo_data_available()) return;
  const uint32_t size = usb_serial_jtag_ll_read_rxfifo(data, sizeof(data));
  if (!memchr(data, 'p', size)) return;
  ble_link::openPairing();
  usb_serial_jtag_ll_write_txfifo(reinterpret_cast<const uint8_t *>("pairing open\n"), 13);
  usb_serial_jtag_ll_txfifo_flush();
}
#endif
}  // namespace

void setup() {
  pinMode(board::kButton, INPUT_PULLUP);
  usb_role::begin();
  extras::begin();
  led::begin();
  ir_tx::begin();
  ble_link::begin(onMessage, onBadLine, onConnection);
#ifndef BOARD_T_EMBED  // There the button selects the flash mode, its menu opens the pairing instead.
  delay(5);
  // For another phone: hold the button while plugging in. See also pollHeldAtStart().
  if (digitalRead(board::kButton) == LOW) ble_link::openPairing();
#endif
}

void loop() {
  ble_link::poll();
  pollButton();
#ifndef BOARD_T_EMBED
  pollHeldAtStart();
#endif
  extras::poll();
  wifi_scan::poll();
  ir_rx::poll();
  hid::poll();
  if (hid::takeChange()) sendHidState();
  if (const auto end = hid::takeTypingEnd(); end != hid::Typing::kNone) {
    JsonDocument doc;
    doc["t"] = "hid.typed";
    doc["ok"] = end == hid::Typing::kDone;
    ble_link::send(doc);
  }
#ifdef DEV_SERIAL
  if (!usb_role::isInput()) pollDevSerial();
#endif
  led::poll(ble_link::pairingOpen());
  if (restart != Restart::kNone && static_cast<int32_t>(millis() - restartAt) >= 0) {
    led::flush();
    extras::beforeRestart();
    ble_link::disconnect();
    usb_role::restartAs(restart == Restart::kInput);
  }
  delay(1);
}
