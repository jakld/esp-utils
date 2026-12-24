#include "screen.h"
#ifdef BOARD_T_EMBED
#include <Preferences.h>
#define LGFX_USE_V1
#include <LovyanGFX.hpp>
#include <atomic>

#include "board.h"
#include "bus.h"
#include "power.h"

extern const uint8_t kSmallFont[] asm("_binary_src_fonts_small_vlw_start");
extern const uint8_t kTitleFont[] asm("_binary_src_fonts_title_vlw_start");
extern const uint8_t kHugeFont[] asm("_binary_src_fonts_huge_vlw_start");

namespace screen {
namespace {
constexpr int kLightSteps = 16;
constexpr uint32_t kFrameMs = 33;
constexpr uint32_t kChoiceMs = 2500;
constexpr uint32_t kDimAfterMs = 30000;  // On battery.

class Panel : public lgfx::LGFX_Device {
 public:
  Panel() {
    auto b = bus_.config();
    b.spi_host = SPI2_HOST;
    b.freq_write = 40000000;
    b.pin_sclk = board::kSck;
    b.pin_mosi = board::kMosi;
    b.pin_miso = board::kMiso;
    b.pin_dc = board::kLcdDc;
    b.use_lock = true;
    b.dma_channel = SPI_DMA_CH_AUTO;
    bus_.config(b);
    panel_.setBus(&bus_);
    auto p = panel_.config();
    p.pin_cs = board::kLcdCs;
    p.pin_rst = -1;
    p.pin_busy = -1;
    p.panel_width = 170;
    p.panel_height = 320;
    p.offset_x = 35;
    p.invert = true;
    p.readable = false;
    p.bus_shared = true;
    panel_.config(p);
    setPanel(&panel_);
  }

 private:
  lgfx::Bus_SPI bus_;
  lgfx::Panel_ST7789 panel_;
};

struct View {
  bool connected = false, pairing = false, input = false, sending = false;
  String knobMode = "volume", detail, text;
  std::vector<Entry> list;
  int selected = 0, direction = 0, menu = -1;
  uint32_t selectedAt = 0, touchedAt = 0, microphoneSince = 0;
  bool choosing() const { return touchedAt && !list.empty() && millis() - touchedAt < kChoiceMs; }
  Activity activity = Activity::kNone, microphone = Activity::kNone;
  Activity shown() const { return microphone != Activity::kNone ? microphone : activity; }
  uint8_t accent[3] = {0x2B, 0xE8, 0xC8};
  uint8_t bars[160] = {};
  size_t barCount = 0;
  bool german = false;
#ifdef QUIET
  uint8_t light = 1;
#else
  uint8_t light = 11;
#endif
  int64_t clockOffset = 0;  // Local time minus uptime in seconds, 0: unknown.
};

Panel panel;
lgfx::LGFX_Sprite canvas;
SemaphoreHandle_t lock;  // For `view`, `dirty` and the pixels.
View view;
bool dirty = true;
bool stopped = false;
uint32_t wokenAt = 0;
std::atomic<uint32_t> pushed{0};

struct Change {
  bool wakes;
  explicit Change(bool wakes = true) : wakes(wakes) { xSemaphoreTake(lock, portMAX_DELAY); }
  ~Change() {
    dirty = true;
    if (wakes) wokenAt = millis();
    xSemaphoreGive(lock);
  }
};

// The backlight driver counts pulses: every one is a step darker, after the darkest comes the brightest.
void setLight(int level) {
  static int shown = 0;
  level = constrain(level, 0, kLightSteps);
  if (level == shown) return;
  if (level == 0) {
    digitalWrite(board::kLcdLight, LOW);
    delay(3);
  } else {
    if (shown == 0) {
      digitalWrite(board::kLcdLight, HIGH);
      shown = kLightSteps;
      delayMicroseconds(30);
    }
    const int pulses = (shown - level + kLightSteps) % kLightSteps;
    portDISABLE_INTERRUPTS();
    for (int i = 0; i < pulses; i++) {
      digitalWrite(board::kLcdLight, LOW);
      delayMicroseconds(1);
      digitalWrite(board::kLcdLight, HIGH);
      delayMicroseconds(1);
    }
    portENABLE_INTERRUPTS();
  }
  shown = level;
}

// Drawing. `v` is a copy, nothing here waits for anyone.

uint32_t mix(uint32_t a, uint32_t b, float t) {
  uint32_t out = 0;
  for (int shift = 0; shift < 24; shift += 8) {
    const int x = a >> shift & 0xFF, y = b >> shift & 0xFF;
    out |= static_cast<uint32_t>(x + (y - x) * t) << shift;
  }
  return out;
}
constexpr uint32_t kBack = 0x0A0D12, kPanel = 0x161B23, kText = 0xF1F4F8, kDim = 0x8A94A3, kFaint = 0x2A323E;
uint32_t color(uint32_t rgb) { return lgfx::color888(rgb >> 16, rgb >> 8 & 0xFF, rgb & 0xFF); }

String fit(String s, int width) {
  if (canvas.textWidth(s) <= width) return s;
  while (s.length() && canvas.textWidth(s + "…") > width) {
    do s.remove(s.length() - 1);
    while (s.length() && (s[s.length() - 1] & 0xC0) == 0x80);  // Whole characters only.
    if (s.length() && (s[s.length() - 1] & 0xC0) == 0xC0) s.remove(s.length() - 1);
  }
  return s + "…";
}

void use(const uint8_t *font) {
  static const uint8_t *loaded = nullptr;
  if (font != loaded) canvas.loadFont(font);
  loaded = font;
}

bool fitsHuge(const String &s, int width) {
  use(kHugeFont);
  return canvas.textWidth(s) <= width;
}

void write(const uint8_t *font, const String &s, int x, int y, uint32_t rgb, lgfx::textdatum_t datum = lgfx::middle_center, int width = 300) {
  use(font);
  canvas.setTextDatum(datum);
  canvas.setTextColor(color(rgb));
  canvas.drawString(fit(s, width), x, y);
}

void drawBar(const View &v, const power::State &p, uint32_t accent) {
  if (v.microphone != Activity::kNone) {
    canvas.fillSmoothCircle(16, 15, 5, color(0xFF4D5E));
    write(kSmallFont, v.german ? "Mikrofon an" : "Microphone on", 28, 15, 0xFF4D5E, lgfx::middle_left, 170);
  } else {
    canvas.fillSmoothCircle(16, 15, 4, color(v.connected ? accent : v.pairing ? 0x4C8DFF : kFaint));
    const char *status = v.connected ? (v.german ? "Verbunden" : "Connected") : v.pairing ? (v.german ? "Koppeln" : "Pairing")
                                                                                         : (v.german ? "Nicht verbunden" : "Not connected");
    write(kSmallFont, status, 28, 15, kDim, lgfx::middle_left, 170);
  }
  if (p.percent < 0) return;
  const uint32_t level = p.percent <= 15 && !p.charging ? 0xFF5C5C : p.charging || p.full ? accent : kText;
  canvas.drawRoundRect(284, 9, 24, 12, 3, color(kDim));
  canvas.fillRect(308, 13, 2, 4, color(kDim));
  canvas.fillRoundRect(286, 11, std::max(2, 20 * p.percent / 100), 8, 2, color(level));
  write(kSmallFont, String(p.percent) + "%", 277, 15, kDim, lgfx::middle_right);
}

void drawPairing(const View &v) {
  const float t = millis() % 1800 / 1800.0f;
  for (int i = 0; i < 3; i++) {
    const float phase = fmodf(t + i / 3.0f, 1.0f);
    canvas.drawCircle(60, 96, 14 + 34 * phase, color(mix(0x4C8DFF, kBack, phase)));
  }
  canvas.fillSmoothCircle(60, 96, 10, color(0x4C8DFF));
  write(kTitleFont, v.german ? "Handy koppeln" : "Pair a phone", 122, 82, kText, lgfx::middle_left, 190);
  write(kSmallFont, v.german ? "EspUtils-App öffnen" : "Open the EspUtils app", 122, 110, kDim, lgfx::middle_left, 190);
}

void drawMenu(const View &v, uint32_t accent) {
  const char *german[] = {"Zurück", "Handy koppeln", "Alle Handys vergessen", "Ausschalten"};
  const char *english[] = {"Back", "Pair a phone", "Forget all phones", "Switch off"};
  for (int i = 0; i < 4; i++) {
    const int y = 48 + i * 32;
    if (i == v.menu) canvas.fillSmoothRoundRect(10, y - 15, 300, 30, 9, color(mix(kBack, accent, 0.25f)));
    write(kSmallFont, (v.german ? german : english)[i], 26, y, i == v.menu ? kText : kDim, lgfx::middle_left, 270);
  }
}

void drawActivity(const View &v, uint32_t accent) {
  static const char *kGerman[] = {"", "Funk hört zu", "Funkspektrum", "NFC sucht", "NFC-Tag aktiv", "2,4 GHz", "WLAN-Suche", "Mikrofon an", "Aufnahme", "Ton"};
  static const char *kEnglish[] = {"", "Radio listening", "Radio spectrum", "NFC scanning", "NFC tag active", "2.4 GHz", "Wi-Fi scan", "Microphone on", "Recording", "Sound"};
  const Activity shown = v.shown();
  const int i = static_cast<int>(shown);
  const bool mic = v.microphone != Activity::kNone;
  const uint32_t tone = mic ? 0xFF4D5E : accent;
  const float pulse = 0.5f + 0.5f * sinf(millis() / 260.0f);
  canvas.fillSmoothCircle(24, 48, 5, color(mix(mix(kBack, tone, 0.3f), tone, pulse)));
  write(kTitleFont, (v.german ? kGerman : kEnglish)[i], 40, 48, kText, lgfx::middle_left, 180);
  String side = mic ? "" : v.detail;
  if (shown == Activity::kRecord) {
    const uint32_t s = (millis() - v.microphoneSince) / 1000;
    char time[12];
    snprintf(time, sizeof(time), "%lu:%02lu", static_cast<unsigned long>(s / 60), static_cast<unsigned long>(s % 60));
    side = time;
  }
  write(kSmallFont, side, 308, 48, kDim, lgfx::middle_right, 120);
  if (v.barCount) {
    const float width = 300.0f / v.barCount;
    for (size_t b = 0; b < v.barCount; b++) {
      const int h = 2 + v.bars[b] * 86 / 255;
      canvas.fillRect(10 + b * width, 162 - h, std::max(1.0f, width - (width > 3 ? 1 : 0)), h,
                      color(mix(mix(kBack, tone, 0.35f), tone, v.bars[b] / 255.0f)));
    }
  } else {
    for (int k = 0; k < 3; k++) {
      const float phase = fmodf(millis() / 1500.0f + k / 3.0f, 1.0f);
      canvas.drawCircle(160, 114, 6 + 40 * phase, color(mix(tone, kBack, phase)));
    }
    canvas.fillSmoothCircle(160, 114, 6, color(tone));
  }
}

void drawChoice(const View &v, uint32_t accent) {
  const int n = v.list.size();
  const Entry &entry = v.list[v.selected];
  const String &name = entry.name;
  // The new name slides in from where the knob came.
  const float age = (millis() - v.selectedAt) / 160.0f;
  const int shift = age < 1 ? v.direction * 26 * (1 - age) * (1 - age) : 0;
  if (n > 1) {
    write(kSmallFont, v.list[(v.selected + n - 1) % n].name, 160, 45 + shift / 2, kDim, lgfx::middle_center, 240);
    write(kSmallFont, v.list[(v.selected + 1) % n].name, 160, 154 + shift / 2, kDim, lgfx::middle_center, 240);
  }
  if (v.sending) canvas.fillSmoothRoundRect(8, 60, 304, 76, 18, color(mix(kBack, accent, 0.35f)));
  const uint32_t text = v.sending ? 0xFFFFFF : kText;
  write(fitsHuge(name, 280) ? kHugeFont : kTitleFont, name, 160, 88 + shift, text);
  // Many remotes have a button of the same name.
  const char *kind = entry.kind == 's' ? (v.german ? "Funk" : "Radio") : (v.german ? "Infrarot" : "Infrared");
  write(kSmallFont, entry.from.length() ? entry.from : String(kind), 160, 122, accent, lgfx::middle_center, n > 1 ? 200 : 290);
  if (n > 1) write(kSmallFont, String(v.selected + 1) + "/" + n, 308, 122, kDim, lgfx::middle_right);
}

void drawInput(const View &v, uint32_t accent) {
  write(kHugeFont, v.german ? "Eingabe" : "Input", 160, 82, kText);
  String mode = v.knobMode == "scroll" ? (v.german ? "Drehen: Scrollen" : "Turn: scroll")
                : v.knobMode == "slides" ? (v.german ? "Drehen: Folien" : "Turn: slides")
                                         : (v.german ? "Drehen: Lautstärke" : "Turn: volume");
  write(kSmallFont, mode, 160, 124, accent);
}

void drawIdle(const View &v, uint32_t accent) {
  String big, below;
  if (v.clockOffset) {
    const int64_t now = v.clockOffset + millis() / 1000;
    char time[8];
    snprintf(time, sizeof(time), "%02d:%02d", static_cast<int>(now / 3600 % 24), static_cast<int>(now / 60 % 60));
    big = time;
    below = v.text;
  } else {
    big = v.text.length() ? v.text : String("EspUtils");
  }
  if (!below.length() && !v.connected) below = v.german ? "App öffnen" : "Open the app";
  write(fitsHuge(big, 300) ? kHugeFont : kTitleFont, big, 160, 88, kText);
  write(below.length() > 26 ? kSmallFont : kTitleFont, below, 160, 132, accent);
}

void draw(const View &v) {
  const uint32_t accent = v.accent[0] << 16 | v.accent[1] << 8 | v.accent[2];
  canvas.fillScreen(color(kBack));
  drawBar(v, power::state(), accent);
  if (v.menu >= 0) drawMenu(v, accent);
  else if (v.pairing) drawPairing(v);
  else if (v.shown() != Activity::kNone && !v.choosing()) drawActivity(v, accent);
  else if (v.input) drawInput(v, accent);
  else if (!v.list.empty()) drawChoice(v, accent);
  else drawIdle(v, accent);
}

void run(void *) {
  uint32_t minute = 0;
  for (;;) {
    vTaskDelay(pdMS_TO_TICKS(kFrameMs));
    const power::State p = power::state();
    static int percent = -2;
    static bool charging = false;
    xSemaphoreTake(lock, portMAX_DELAY);
    if (stopped) {
      xSemaphoreGive(lock);
      vTaskDelete(nullptr);
    }
    const uint32_t now = millis();
    const bool moving = view.pairing || view.shown() != Activity::kNone || now - view.selectedAt < 200;
    const bool due = dirty || moving || p.percent != percent || p.charging != charging || now / 5000 != minute;
    const View copy = due ? view : View{};
    const bool dim = !p.usb && !moving && now - wokenAt > kDimAfterMs;
    const int light = dim ? 1 : view.light;
    dirty = false;
    if (due) draw(copy);  // Holding the lock, so a test never reads half a picture.
    xSemaphoreGive(lock);
    if (due) {
      percent = p.percent;
      charging = p.charging;
      minute = now / 5000;
      bus::Guard guard;
      canvas.pushSprite(&panel, 0, 0);
      pushed++;
    }
    setLight(light);
  }
}

void save() {
  Preferences prefs;
  if (!prefs.begin("screen", false)) return;
  prefs.putUChar("light", view.light);
  prefs.putString("text", view.text);
  prefs.putBool("de", view.german);
  prefs.end();
}
}  // namespace

void begin() {
  lock = xSemaphoreCreateMutex();
  pinMode(board::kLcdLight, OUTPUT);
  digitalWrite(board::kLcdLight, LOW);
  Preferences prefs;
  if (prefs.begin("screen", true)) {
    view.light = prefs.getUChar("light", view.light);
    view.text = prefs.getString("text", "");
    view.german = prefs.getBool("de", false);
    prefs.end();
  }
  {
    bus::Guard guard;
    panel.init();
    panel.setRotation(3);
    panel.fillScreen(0);
  }
  canvas.setPsram(true);
  canvas.setColorDepth(16);
  configASSERT(canvas.createSprite(kWidth, kHeight));
  xTaskCreatePinnedToCore(run, "screen", 8192, nullptr, 1, nullptr, 0);
}

void off() {
  xSemaphoreTake(lock, portMAX_DELAY);
  stopped = true;
  xSemaphoreGive(lock);
  delay(80);
  digitalWrite(board::kLcdLight, LOW);
  bus::Guard guard;
  panel.sleep();
}

void setLink(bool connected, bool pairing) {
  if (connected == view.connected && pairing == view.pairing) return;
  Change change;
  view.connected = connected;
  view.pairing = pairing;
}
void setInput(bool on, const char *knobMode) {
  if (on == view.input && view.knobMode == knobMode) return;
  Change change;
  view.input = on;
  view.knobMode = knobMode;
}
void setChoices(std::vector<Entry> list, int selected) {
  Change change;
  view.list = std::move(list);
  view.selected = selected;
}
void touchChoice() {
  Change change;
  view.touchedAt = millis();
}
void select(int index, int direction) {
  Change change;
  if (index < static_cast<int>(view.list.size())) view.selected = index;
  view.direction = direction;
  view.selectedAt = view.touchedAt = millis();
}
void setSending(bool sending) {
  if (sending == view.sending) return;
  Change change;
  view.sending = sending;
}
void setMenu(int index) {
  Change change;
  view.menu = index;
}
void setAccent(uint8_t r, uint8_t g, uint8_t b) {
  // A dark LED colour would make the text unreadable.
  const int peak = std::max({r, g, b, uint8_t{1}});
  Change change(false);
  view.accent[0] = std::max(40, r * 255 / peak);
  view.accent[1] = std::max(40, g * 255 / peak);
  view.accent[2] = std::max(40, b * 255 / peak);
}
void setActivity(Activity activity, const char *detail) {
  Change change;
  if (activity == Activity::kMic || activity == Activity::kRecord) {
    view.barCount = 0;
    view.microphone = activity;
    view.microphoneSince = millis();
    return;
  }
  if (view.activity != activity && view.microphone == Activity::kNone) view.barCount = 0;
  view.activity = activity;
  view.detail = detail;
}
void clearActivity(Activity activity) {
  Change change;
  if (view.shown() == activity) view.barCount = 0;
  if (view.microphone == activity) view.microphone = Activity::kNone;
  if (view.activity == activity) view.activity = Activity::kNone;
}
uint32_t frames() { return pushed; }
void setBars(Activity activity, const uint8_t *values, size_t n) {
  Change change(false);
  if (view.shown() != activity) return;
  view.barCount = std::min(n, sizeof(view.bars));
  memcpy(view.bars, values, view.barCount);
}

void describe(JsonObject out) {
  xSemaphoreTake(lock, portMAX_DELAY);
  out["bri"] = view.light;
  out["text"] = view.text;
  xSemaphoreGive(lock);
}

const char *apply(JsonObjectConst in) {
  const int light = in["bri"] | static_cast<int>(view.light);
  if (light < 1 || light > kLightSteps) return "bad_brightness";
  const char *text = in["text"] | view.text.c_str();
  if (strlen(text) > 120) return "too_long";
  const String copy = text;
  {
    Change change;
    view.light = light;
    view.text = copy;
    if (in["lang"].is<const char *>()) view.german = !strcmp(in["lang"], "de");
    if (in["time"].is<int64_t>()) view.clockOffset = in["time"].as<int64_t>() - millis() / 1000;
  }
  // The time comes with every connection and is nothing to store.
  if (!in["bri"].isNull() || !in["text"].isNull() || !in["lang"].isNull()) save();
  return nullptr;
}

bool copyRows(int y, int rows, uint8_t *out) {
  if (rows < 1 || rows > kHeight || y < 0 || y > kHeight - rows) return false;
  xSemaphoreTake(lock, portMAX_DELAY);
  memcpy(out, static_cast<const uint8_t *>(canvas.getBuffer()) + y * kWidth * 2, rows * kWidth * 2);
  xSemaphoreGive(lock);
  return true;
}
}  // namespace screen
#endif
