#include <Arduino.h>

#include "board.h"
#include "ir_rx.h"
#include "ir_signal.h"
#include "ir_tx.h"
#include "led.h"
#include "link.h"

namespace {
std::shared_ptr<const IrSignal> armed;  // What the button sends. Owned by the main loop.

void sendButton(bool down) {
  JsonDocument doc;
  doc["t"] = "button";
  doc["down"] = down;
  usb_link::send(doc);
}

void onButton(bool down) {
  sendButton(down);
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

void sendInfo(int id) {
  JsonDocument doc;
  doc["t"] = "info";
  if (id >= 0) doc["id"] = id;
  doc["proto"] = usb_link::kProtocolVersion;
#ifdef IR_DRY_RUN
  doc["fw"] = FW_VERSION "-dry-run";
#else
  doc["fw"] = FW_VERSION;
#endif
  doc["board"] = board::kName;
  static const uint32_t boot = esp_random();  // Tells the app that the chip restarted and forgot the armed signal.
  doc["boot"] = boot;
  // Features check these, so an app update can cope with older firmware.
  for (const char *cap : {"button", "led", "ir.tx", "ir.learn"}) doc["caps"].add(cap);
  led::describe(doc["led"].to<JsonObject>());
  doc["armed"] = armed != nullptr;
  usb_link::send(doc);
}

void replyRaw(int id, const char *type, const std::vector<uint32_t> &raw) {
  JsonDocument doc;
  doc["t"] = type;
  if (id >= 0) doc["id"] = id;
  auto arr = doc["raw"].to<JsonArray>();
  for (uint32_t us : raw) arr.add(us);
  usb_link::send(doc);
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
  if (type == "led.set") {
    error = led::apply(doc.as<JsonObjectConst>());
  } else if (type == "ir.arm") {
    // A refused signal also disarms: the button must never send something other than what the app shows.
    armed = doc["sig"].isNull() ? nullptr : signalFor(doc, error);
    if (!armed && !error) error = "bad_signal";
  } else if (type == "ir.disarm") {
    ir_tx::releaseAll();
    armed = nullptr;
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
  } else if (type == "test.button") {
    onButton(doc["down"] | false);
  } else {
    error = "unknown_type";
  }

  if (error) usb_link::error(id, error);
  else usb_link::ack(id);
}

void onBadLine(const char *code) { usb_link::error(-1, code); }
}  // namespace

void setup() {
  pinMode(board::kButton, INPUT_PULLUP);
  led::begin();
  ir_tx::begin();
  usb_link::begin(onMessage, onBadLine);
  sendInfo(-1);
}

void loop() {
  usb_link::poll();
  pollButton();
  ir_rx::poll();
  led::poll();
  delay(1);
}
