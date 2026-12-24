#include "extras.h"
#ifdef BOARD_T_EMBED
#include <Arduino.h>
#include <Preferences.h>
#include <mbedtls/base64.h>

#include "audio.h"
#include "bus.h"
#include "favourites.h"
#include "hid.h"
#include "knob.h"
#include "led.h"
#include "link.h"
#include "nfc.h"
#include "nrf24.h"
#include "power.h"
#include "screen.h"
#include "storage.h"
#include "subghz.h"
#include "usb_role.h"
#include "wifi_scan.h"

namespace extras {
namespace {
enum MenuItem : int { kBack, kPair, kForget, kSwitchOff, kMenuItems };
int menu = -1;
uint32_t menuAt = 0;
String knobMode = "volume";  // While the device is a keyboard: volume, scroll or slides.
bool connected = false;

void openMenu(int item) {
  menu = item;
  menuAt = millis();
  screen::setMenu(item);
}

void choose() {
  const int item = menu;
  openMenu(-1);
  if (item == kPair) ble_link::openPairing();
  if (item == kForget) {
    ble_link::forgetAll();
    ble_link::openPairing();
  }
  if (item == kSwitchOff) power::sleep();
}

void turnAsInput(int steps) {
  JsonDocument doc;
  if (knobMode == "scroll") {
    doc["w"] = constrain(-steps, -20, 20);
    hid::mouse(doc.as<JsonObjectConst>());
    return;
  }
  for (int i = 0; i < min(abs(steps), 5); i++) {
    if (knobMode == "slides") {
      auto keys = doc["keys"].to<JsonArray>();
      keys.add(0);
      keys.add(steps > 0 ? 0x4F : 0x50);  // Right, left.
      hid::type(doc.as<JsonObjectConst>());
    } else {
      doc["use"] = steps > 0 ? 0xE9 : 0xEA;
      hid::media(doc.as<JsonObjectConst>());
    }
  }
}

void pressAsInput() {
  JsonDocument doc;
  if (knobMode == "scroll") {
    doc["b"] = 1;
    hid::mouse(doc.as<JsonObjectConst>());
    doc["b"] = 0;
    hid::mouse(doc.as<JsonObjectConst>());
  } else if (knobMode == "volume") {
    doc["use"] = 0xE2;
    hid::media(doc.as<JsonObjectConst>());
  }
}

void sendState(const char *type, void (*describe)(JsonObject)) {
  JsonDocument doc;
  doc["t"] = type;
  describe(doc.as<JsonObject>());
  ble_link::send(doc);
}

const char *setKnob(JsonObjectConst in) {
  const String mode = in["mode"] | "";
  if (mode != "volume" && mode != "scroll" && mode != "slides") return "bad_mode";
  knobMode = mode;
  Preferences prefs;
  if (prefs.begin("knob", false)) {
    prefs.putString("mode", mode);
    prefs.end();
  }
  return nullptr;
}

#ifdef DEV_SERIAL
const char *sendPixels(int id, JsonObjectConst in) {
  const int y = in["y"] | 0, rows = in["rows"] | 8;
  if (rows < 1 || rows > 10) return "bad_rows";
  std::vector<uint8_t> pixels(rows * screen::kWidth * 2);
  if (!screen::copyRows(y, rows, pixels.data())) return "bad_rows";
  std::vector<uint8_t> text(pixels.size() * 4 / 3 + 8);
  size_t size = 0;
  mbedtls_base64_encode(text.data(), text.size(), &size, pixels.data(), pixels.size());
  JsonDocument doc;
  doc["t"] = "test.screen";
  doc["id"] = id;
  doc["data"] = reinterpret_cast<const char *>(text.data());
  ble_link::send(doc);
  return nullptr;
}
#endif
}  // namespace

void begin() {
  Preferences prefs;
  if (prefs.begin("knob", true)) {
    knobMode = prefs.getString("mode", knobMode);
    prefs.end();
  }
  bus::begin();
  power::begin();  // Before the display: the device may only be checking whether it was plugged in.
  knob::begin();
  screen::begin();
  subghz::begin();
  nrf24::begin();
  nfc::begin();
  audio::begin();
  favourites::begin();
}

void poll() {
  screen::setLink(connected, ble_link::pairingOpen());
  screen::setInput(usb_role::isInput(), knobMode.c_str());
  power::poll(connected);
  wifi_scan::poll();
  if (connected && power::takeChange()) sendState("power.state", power::describe);

  if (const int steps = knob::takeSteps()) {
    power::touched();
    led::turned(steps);
    if (menu >= 0) openMenu(constrain(menu + steps, 0, kMenuItems - 1));
    else if (usb_role::isInput()) turnAsInput(steps);
    else favourites::turn(steps);
    JsonDocument doc;
    doc["t"] = "knob";
    doc["d"] = steps;
    ble_link::send(doc);
  }
  const auto key = knob::takeKey();
  if (key != knob::Key::kNone) {
    power::touched();
    if (menu >= 0) openMenu(-1);
    else if (key == knob::Key::kLong) openMenu(kBack);
    JsonDocument doc;
    doc["t"] = "key";
    doc["long"] = key == knob::Key::kLong;
    ble_link::send(doc);
  }
  if (menu >= 0 && millis() - menuAt > 15000) openMenu(-1);
}

bool onButton(bool down, bool armed) {
  static bool swallowed = false;
  power::touched();
  led::pressed(down);
  if (down && menu >= 0) {
    swallowed = true;
    choose();
    return true;
  }
  if (!down && swallowed) {
    swallowed = false;
    return true;
  }
  if (usb_role::isInput()) {
    if (down) pressAsInput();
    return true;
  }
  // Let go is let go, whatever was chosen when it was pressed.
  if (!down) favourites::press(false);
  if (armed && (!down || favourites::onApp())) return false;
  if (down) favourites::press(true);
  return true;
}

void onConnection(bool now) {
  connected = now;
  if (now) return;
  subghz::abortApp();
  subghz::stop();
  nrf24::stop();
  nfc::stop();
  audio::stopMicrophone();
  audio::stopSound();
}

void beforeRestart() { audio::shutdown(); }

void setArmed(const char *name, const char *from, uint32_t tag) { favourites::setApp(name, from, tag); }

void describe(JsonObject info) {
  auto caps = info["caps"];
  for (const char *cap : {"ring", "knob", "screen", "power", "fav", "wifi", "mic", "sound", "sd"}) caps.add(cap);
  if (nrf24::present()) caps.add("nrf");
  if (nfc::present()) caps.add("nfc");
  if (subghz::present()) {
    caps.add("sub");
    subghz::describe(info["sub"].to<JsonObject>());
  }
  power::describe(info["power"].to<JsonObject>());
  screen::describe(info["screen"].to<JsonObject>());
  info["knob"] = knobMode;
  info["fav"] = favourites::revision();
#ifdef DEV_SERIAL
  favourites::describe(info["choice"].to<JsonObject>());
#endif
}

bool handle(const char *name, int id, JsonDocument &doc, const char *&error, bool &replied) {
  const String type = name;
  const auto in = doc.as<JsonObjectConst>();
  if (type == "screen.set") {
    error = screen::apply(in);
  } else if (type == "power.set") {
    error = power::apply(in);
  } else if (type == "power.off") {
    ble_link::ack(id);
    delay(150);
    power::sleep();
  } else if (type == "knob.set") {
    error = setKnob(in);
  } else if (type == "fav.clear") {
    error = favourites::clear();
  } else if (type == "fav.add") {
    error = favourites::add(in);
  } else if (type == "fav.save") {
    error = favourites::save(in);
  } else if (type == "sub.send" || type == "sub.hold") {
    if (auto signal = SubSignal::parse(doc["sig"], error)) error = subghz::press(signal, subghz::Source::kApp, type == "sub.hold");
  } else if (type == "sub.keep") {
    subghz::keepAlive();
    replied = true;
  } else if (type == "sub.release") {
    subghz::release(subghz::Source::kApp);
  } else if (type == "sub.listen") {
    error = subghz::listen(in);
  } else if (type == "sub.scan") {
    error = subghz::scan(in);
  } else if (type == "sub.set") {
    error = subghz::configure(in);
  } else if (type == "nrf.scan") {
    error = nrf24::scan(in);
  } else if (type == "wifi.scan") {
    error = wifi_scan::start(id);
    replied = !error;
  } else if (type == "nfc.scan") {
    error = nfc::scan(in);
  } else if (type == "nfc.write") {
    error = nfc::write(in);
  } else if (type == "nfc.emulate") {
    error = nfc::emulate(in);
  } else if (type == "nfc.stop") {
    nfc::stop();
  } else if (type == "mic.listen") {
    error = audio::microphone(in);
  } else if (type.startsWith("sound.")) {
    error = audio::play(type, in);
  } else if (type.startsWith("fs.")) {
    error = storage::handle(type, id, in, replied);
#ifdef DEV_SERIAL
  } else if (type == "test.screen") {
    error = sendPixels(id, in);
    replied = !error;
  } else if (type == "test.nfc") {
    JsonDocument reply;
    reply["t"] = "test.nfc";
    reply["id"] = id;
    error = nfc::raw(in, reply.as<JsonObject>());
    replied = !error;
    if (replied) ble_link::send(reply);
  } else if (type == "test.knob") {
    favourites::turn(doc["d"] | 1);
  } else if (type == "test.menu") {
    openMenu(doc["item"] | -1);
#endif
  } else {
    return false;
  }
  return true;
}
}  // namespace extras
#endif
