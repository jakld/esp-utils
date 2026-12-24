#include "favourites.h"
#ifdef BOARD_T_EMBED
#include <LittleFS.h>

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
  String name;
  std::shared_ptr<const IrSignal> ir;
  std::shared_ptr<const SubSignal> sub;
};
std::vector<Item> items, draft;
File draftFile;
int selected = 0;
uint32_t rev = 0;

const char *parse(JsonObjectConst in, Item &out) {
  const char *name = in["name"] | "";
  if (!*name || strlen(name) > 60) return "bad_name";
  out.name = name;
  const char *error = nullptr;
  if (in["ir"].is<JsonObjectConst>()) out.ir = IrSignal::parse(in["ir"], error);
  else if (in["sub"].is<JsonObjectConst>()) out.sub = SubSignal::parse(in["sub"], error);
  else error = "bad_signal";
  return error;
}

void show() {
  std::vector<screen::Entry> list;
  for (const auto &item : items) list.push_back({item.name, item.sub ? 's' : 'i'});
  selected = 0;
  screen::setFavourites(std::move(list));
}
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
  if (items.empty()) return;
  const int n = items.size();
  selected = ((selected + steps) % n + n) % n;
  screen::select(selected, steps > 0 ? 1 : -1);
}

void press(bool down) {
  if (!down) {
    ir_tx::release(ir_tx::Source::kButton);
    subghz::release(subghz::Source::kButton);
  } else if (!items.empty()) {
    const Item &item = items[selected];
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
  show();
  return nullptr;
}
}  // namespace favourites
#endif
