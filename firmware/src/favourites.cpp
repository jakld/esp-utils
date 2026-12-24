#include "favourites.h"
#ifdef BOARD_T_EMBED
#include <LittleFS.h>

#include <algorithm>

#include "ir_signal.h"
#include "ir_tx.h"
#include "screen.h"
#include "subghz.h"

namespace favourites {
namespace {
constexpr size_t kMax = 24;
constexpr const char *kFile = "/favourites.jsonl";
constexpr const char *kDraft = "/favourites.new";
struct Item {
  String name, from;
  std::shared_ptr<const IrSignal> ir;
  std::shared_ptr<const SubSignal> sub;
};
std::vector<Item> items, draft;
File draftFile;
int selected = 0;  // The signal from the app is the first one, if there is one.
struct {
  bool set = false;
  String name, from;
  uint32_t tag = 0;
} app;
bool turned = false;
uint32_t rev = 0;

const char *parse(JsonObjectConst in, Item &out) {
  const char *name = in["name"] | "";
  if (!*name || strlen(name) > 60) return "bad_name";
  out.name = name;
  const char *from = in["from"] | "";
  if (strlen(from) > 60) return "bad_name";
  out.from = from;
  const char *error = nullptr;
  if (in["ir"].is<JsonObjectConst>()) out.ir = IrSignal::parse(in["ir"], error);
  else if (in["sub"].is<JsonObjectConst>()) out.sub = SubSignal::parse(in["sub"], error);
  else error = "bad_signal";
  return error;
}

void show() {
  std::vector<screen::Entry> list;
  if (app.set) list.push_back({app.name, app.from, 'i'});
  for (const auto &item : items) list.push_back({item.name, item.from, item.sub ? 's' : 'i'});
  selected = std::clamp<int>(selected, 0, std::max<int>(0, list.size() - 1));
  screen::setChoices(std::move(list), selected);
}

int count() { return items.size() + app.set; }
}  // namespace

void begin() {
  if (!LittleFS.begin(true, "/flash", 5, "spiffs")) return;
  File file = LittleFS.open(kFile);
  if (!file) return;
  while (file.available()) {
    JsonDocument doc;
    if (deserializeJson(doc, file)) break;
    if (doc["rev"].is<uint32_t>()) {
      rev = doc["rev"];
      break;
    }
    Item item;
    if (!parse(doc.as<JsonObjectConst>(), item)) items.push_back(std::move(item));
  }
  show();
}

bool empty() { return items.empty(); }
uint32_t revision() { return rev; }

void turn(int steps) {
  const int n = count();
  if (!n) return;
  turned = true;
  selected = ((selected + steps) % n + n) % n;
  screen::select(selected, steps > 0 ? 1 : -1);
}

bool onApp() { return app.set && selected == 0; }

void setApp(const char *name, const char *from, uint32_t tag) {
  if (!name) {
    if (app.set && selected > 0) selected--;
    app = {};
    return show();
  }
  // Something else was picked in the app, so that is what the user wants now. The same again, as after every new
  // connection, or the first one after a start must not take away what the knob was turned to.
  const bool other = app.set ? app.name != name || app.from != from || app.tag != tag : !turned;
  if (!app.set && !other) selected++;
  if (other) selected = 0;
  app = {true, name, from, tag};
  show();
}

void describe(JsonObject out) {
  out["index"] = selected;
  out["count"] = count();
  out["app"] = onApp();
  if (count()) out["name"] = onApp() ? app.name : items[selected - app.set].name;
}

void press(bool down) {
  if (!down) {
    ir_tx::release(ir_tx::Source::kButton);
    subghz::release(subghz::Source::kButton);
  } else if (!onApp() && !items.empty()) {
    const Item &item = items[selected - app.set];
    screen::touchChoice();
    if (item.ir) ir_tx::press(item.ir, ir_tx::Source::kButton, true);
    else subghz::press(item.sub, subghz::Source::kButton, true);
  }
}

const char *clear() {
  draft.clear();
  draftFile = LittleFS.open(kDraft, "w");
  return draftFile ? nullptr : "storage";
}

const char *add(JsonObjectConst in) {
  if (!draftFile) return "not_started";
  if (draft.size() >= kMax) return "full";
  Item item;
  if (const char *error = parse(in, item)) return error;
  if (serializeJson(in, draftFile) != measureJson(in) || draftFile.print('\n') != 1) {
    draftFile.close();
    return "storage";
  }
  draft.push_back(std::move(item));
  return nullptr;
}

const char *save(JsonObjectConst in) {
  if (!draftFile) return "not_started";
  JsonDocument end;
  end["rev"] = in["rev"] | 0u;
  const bool complete = serializeJson(end, draftFile) == measureJson(end);
  draftFile.close();
  if (!complete) return "storage";
  if (!LittleFS.rename(kDraft, kFile)) return "storage";
  items = std::move(draft);
  draft.clear();
  rev = in["rev"] | 0u;
  selected = 0;
  show();
  return nullptr;
}
}  // namespace favourites
#endif
