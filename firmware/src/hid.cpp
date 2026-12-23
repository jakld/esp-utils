#include "hid.h"

#include <Arduino.h>
#include <USBHID.h>
#include <tusb.h>

#include <atomic>
#include <deque>

#include "usb_role.h"

namespace hid {
namespace {
constexpr uint32_t kKeepAliveMs = 1000;
constexpr uint32_t kKeyGapMs = 8;  // Some hosts lose keys that change faster.
constexpr size_t kMaxReports = 64;
constexpr size_t kMaxStrokes = 512;

const uint8_t kDescriptor[] = {
    TUD_HID_REPORT_DESC_KEYBOARD(HID_REPORT_ID(HID_REPORT_ID_KEYBOARD)),
    TUD_HID_REPORT_DESC_MOUSE(HID_REPORT_ID(HID_REPORT_ID_MOUSE)),
    TUD_HID_REPORT_DESC_CONSUMER(HID_REPORT_ID(HID_REPORT_ID_CONSUMER_CONTROL)),
};
std::atomic<uint8_t> hostLeds{0};

class Device : public USBHIDDevice {
 public:
  uint16_t _onGetDescriptor(uint8_t *buffer) override {
    memcpy(buffer, kDescriptor, sizeof(kDescriptor));
    return sizeof(kDescriptor);
  }
  void _onOutput(uint8_t id, const uint8_t *buffer, uint16_t size) override {
    if (id == HID_REPORT_ID_KEYBOARD && size > 0) hostLeds = buffer[0];
  }
};

struct Report {
  uint8_t id;
  uint8_t size;
  uint8_t data[8];
};
struct Stroke {
  uint8_t modifiers, key;
};

USBHID *usb = nullptr;
std::deque<Report> reports;
std::deque<Stroke> strokes;
bool strokeDown = false, typingDone = false;
uint8_t lastButtons = 0;
bool keysHeld = false;
uint32_t lastAlive = 0, lastKeyAt = 0;
int shownState = -1;

int state() { return (tud_mounted() && !tud_suspended() ? 1 : 0) | (hostLeds & KEYBOARD_LED_CAPSLOCK ? 2 : 0); }

bool push(uint8_t id, const void *data, uint8_t size) {
  if (reports.size() >= kMaxReports) return false;
  Report report{id, size, {}};
  memcpy(report.data, data, size);
  reports.push_back(report);
  return true;
}

bool inRange(JsonVariantConst value, int low, int high, int &out) {
  if (value.isNull()) return true;
  if (!value.is<int>()) return false;
  out = value.as<int>();
  return out >= low && out <= high;
}

void pushRelease() {
  const uint8_t none[8] = {};
  push(HID_REPORT_ID_KEYBOARD, none, 8);
  push(HID_REPORT_ID_MOUSE, none, sizeof(hid_mouse_report_t));
  push(HID_REPORT_ID_CONSUMER_CONTROL, none, 2);
  keysHeld = false;
  lastButtons = 0;
}

void flushOne() {
  const Report report = reports.front();
  const bool isKeys = report.id == HID_REPORT_ID_KEYBOARD;
  if (isKeys && millis() - lastKeyAt < kKeyGapMs) return;
  if (usb->SendReport(report.id, report.data, report.size, 20)) reports.pop_front();
  if (isKeys) lastKeyAt = millis();
}
}  // namespace

void begin() {
  static Device device;
  usb = new USBHID();
  USBHID::addDevice(&device, sizeof(kDescriptor));
  usb->begin();
}

void end() {
  releaseAll();
  const uint32_t startedAt = millis();
  while (!reports.empty() && millis() - startedAt < 150) poll();
  tud_disconnect();
  delay(60);  // The host has to notice before the pins change hands.
}

void releaseAll() {
  strokes.clear();
  strokeDown = false;
  reports.clear();
  pushRelease();
}

void poll() {
  if (!usb) return;
  if ((keysHeld || lastButtons) && millis() - lastAlive > kKeepAliveMs) {
    reports.clear();
    pushRelease();
  }
  if (!tud_mounted()) {
    // Nobody to type for. Late keys must not appear on the next computer.
    reports.clear();
    if (!strokes.empty()) typingDone = true;
    strokes.clear();
    strokeDown = false;
    return;
  }
  if (tud_suspended()) {
    if (!reports.empty() || !strokes.empty()) tud_remote_wakeup();
    return;
  }
  for (int i = 0; i < 4 && !reports.empty() && usb->ready(); i++) flushOne();
  if (reports.empty() && !strokes.empty()) {
    uint8_t report[8] = {};
    if (!strokeDown) {
      report[0] = strokes.front().modifiers;
      report[2] = strokes.front().key;
    } else {
      strokes.pop_front();
      typingDone = strokes.empty();
    }
    strokeDown = !strokeDown;
    push(HID_REPORT_ID_KEYBOARD, report, sizeof(report));
  }
}

void describe(JsonObject out) {
  const int now = usb ? state() : 0;
  out["on"] = usb_role::isInput();
  out["host"] = (now & 1) != 0;
  out["caps"] = (now & 2) != 0;
}

bool takeChange() {
  if (!usb) return false;
  const int now = state();
  if (now == shownState) return false;
  shownState = now;
  return true;
}

bool takeTypingDone() {
  const bool done = typingDone;
  typingDone = false;
  return done;
}

const char *keys(JsonObjectConst in) {
  if (!usb) return "hid_off";
  uint8_t report[8] = {};
  int modifiers = 0;
  if (!inRange(in["mod"], 0, 255, modifiers)) return "bad_key";
  report[0] = modifiers;
  const JsonArrayConst list = in["keys"];
  if (list.size() > 6) return "bad_key";
  bool held = modifiers != 0;
  for (size_t i = 0; i < list.size(); i++) {
    int key = -1;
    if (!inRange(list[i], 1, 231, key) || key < 0) return "bad_key";
    report[2 + i] = key;
    held = true;
  }
  if (!push(HID_REPORT_ID_KEYBOARD, report, sizeof(report))) return "busy";
  keysHeld = held;
  keepAlive();
  return nullptr;
}

const char *mouse(JsonObjectConst in) {
  if (!usb) return "hid_off";
  int buttons = lastButtons, x = 0, y = 0, wheel = 0, pan = 0;
  if (!inRange(in["b"], 0, 31, buttons) || !inRange(in["x"], -2000, 2000, x) || !inRange(in["y"], -2000, 2000, y) ||
      !inRange(in["w"], -127, 127, wheel) || !inRange(in["h"], -127, 127, pan)) {
    return "bad_mouse";
  }
  // Movement adds up while the host is slower than the finger.
  if (!reports.empty() && reports.back().id == HID_REPORT_ID_MOUSE && reports.back().data[0] == buttons) {
    auto *last = reinterpret_cast<hid_mouse_report_t *>(reports.back().data);
    const int sumX = last->x + x, sumY = last->y + y, sumWheel = last->wheel + wheel, sumPan = last->pan + pan;
    if (abs(sumX) <= 127 && abs(sumY) <= 127 && abs(sumWheel) <= 127 && abs(sumPan) <= 127) {
      last->x = sumX;
      last->y = sumY;
      last->wheel = sumWheel;
      last->pan = sumPan;
      keepAlive();
      return nullptr;
    }
  }
  const int steps = std::max(1, (std::max(abs(x), abs(y)) + 126) / 127);
  if (reports.size() + steps > kMaxReports) return "busy";
  int doneX = 0, doneY = 0;
  for (int i = 1; i <= steps; i++) {
    hid_mouse_report_t report{};
    report.buttons = buttons;
    report.x = x * i / steps - doneX;
    report.y = y * i / steps - doneY;
    doneX += report.x;
    doneY += report.y;
    if (i == steps) {
      report.wheel = wheel;
      report.pan = pan;
    }
    push(HID_REPORT_ID_MOUSE, &report, sizeof(report));
  }
  lastButtons = buttons;
  keepAlive();
  return nullptr;
}

const char *media(JsonObjectConst in) {
  if (!usb) return "hid_off";
  int usage = -1;
  if (!inRange(in["use"], 1, 0x3FF, usage) || usage < 0) return "bad_key";
  if (reports.size() + 2 > kMaxReports) return "busy";
  const uint16_t down = usage, up = 0;
  push(HID_REPORT_ID_CONSUMER_CONTROL, &down, sizeof(down));
  push(HID_REPORT_ID_CONSUMER_CONTROL, &up, sizeof(up));
  return nullptr;
}

const char *type(JsonObjectConst in) {
  if (!usb) return "hid_off";
  if (!tud_mounted()) return "no_host";
  const JsonArrayConst list = in["keys"];  // modifiers, key, modifiers, key, ...
  const size_t count = list.size() / 2;
  if (count == 0 || list.size() % 2) return "bad_key";
  if (strokes.size() + count > kMaxStrokes) return "busy";
  std::vector<Stroke> parsed;
  parsed.reserve(count);
  int modifiers = -1;
  for (JsonVariantConst value : list) {
    int number = -1;
    if (!inRange(value, 0, modifiers < 0 ? 255 : 231, number) || number < 0) return "bad_key";
    if (modifiers < 0) {
      modifiers = number;
    } else {
      parsed.push_back({static_cast<uint8_t>(modifiers), static_cast<uint8_t>(number)});
      modifiers = -1;
    }
  }
  strokes.insert(strokes.end(), parsed.begin(), parsed.end());
  return nullptr;
}

void keepAlive() { lastAlive = millis(); }
}  // namespace hid
