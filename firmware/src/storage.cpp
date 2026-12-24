#include "storage.h"
#ifdef BOARD_T_EMBED
#include <SD.h>
#include <mbedtls/base64.h>

#include "audio.h"
#include "board.h"
#include "bus.h"
#include "link.h"

namespace storage {
namespace {
constexpr size_t kChunk = 3072;
constexpr int kPage = 60;

bool inHome(const String &path) { return path.startsWith("/EspUtils/") && path.length() > 10; }
}  // namespace

fs::FS &card() { return SD; }

bool mount() {
  static bool mounted = false;
  bus::Guard guard;
  if (mounted) {
    // A removed card is only noticed by asking it something.
    File root = SD.open("/");
    if (root && root.isDirectory() && SD.sectorSize() > 0) {
      uint8_t sector[512];
      if (SD.readRAW(sector, 0)) return true;
    }
    SD.end();
  }
  mounted = SD.begin(board::kSdCs, SPI, 16000000, "/sd", 5, false);  // false: never formats.
  if (!mounted) SD.end();
  return mounted;
}

bool validPath(const char *path) {
  return path && path[0] == '/' && strlen(path) < 200 && !strstr(path, "..") && !strchr(path, '\\');
}

String newFile(const char *prefix, const char *extension) {
  bus::Guard guard;
  if (!SD.exists(kHome)) SD.mkdir(kHome);
  for (int i = 1; i < 10000; i++) {
    char name[60];
    snprintf(name, sizeof(name), "%s/%s-%04d.%s", kHome, prefix, i, extension);
    if (!SD.exists(name)) return name;
  }
  return "";
}

const char *handle(const String &type, int id, JsonObjectConst in, bool &replied) {
  const String path = in["path"] | "/";
  if (!validPath(path.c_str())) return "bad_path";
  if (!mount()) return "no_card";
  bus::Guard guard;
  JsonDocument doc;
  doc["t"] = type;
  if (id >= 0) doc["id"] = id;

  if (type == "fs.info") {
    doc["total"] = SD.totalBytes() / 1024 / 1024;
    doc["used"] = SD.usedBytes() / 1024 / 1024;
  } else if (type == "fs.list") {
    File dir = SD.open(path);
    if (!dir || !dir.isDirectory()) return "not_found";
    const int from = in["from"] | 0;
    auto items = doc["items"].to<JsonArray>();
    int i = 0;
    // Opening a file is slow in a large folder, so the ones before are only counted.
    for (; i < from; i++)
      if (!dir.getNextFileName().length()) break;
    const uint32_t startedAt = millis();
    for (File file = i < from ? File() : dir.openNextFile(); file; file = dir.openNextFile(), i++) {
      if (i == from + kPage || (i > from && millis() - startedAt > 250)) {
        doc["next"] = i;
        break;
      }
      auto item = items.add<JsonObject>();
      item["n"] = String(file.name());
      if (file.isDirectory()) item["d"] = true;
      else item["s"] = static_cast<uint32_t>(file.size());
    }
  } else if (type == "fs.get") {
    File file = SD.open(path);
    if (!file || file.isDirectory()) return "not_found";
    const uint32_t offset = in["off"] | 0u;
    if (offset > file.size() || !file.seek(offset)) return "bad_offset";
    std::vector<uint8_t> data(kChunk);
    const size_t n = file.read(data.data(), kChunk);
    std::vector<uint8_t> text(n * 4 / 3 + 8);
    size_t length = 0;
    mbedtls_base64_encode(text.data(), text.size(), &length, data.data(), n);
    doc["size"] = static_cast<uint32_t>(file.size());
    doc["off"] = offset;
    doc["data"] = String(reinterpret_cast<const char *>(text.data()));
  } else if (type == "fs.put") {
    if (!inHome(path)) return "read_only";
    const char *text = in["data"] | "";
    std::vector<uint8_t> data(strlen(text) * 3 / 4 + 4);
    size_t length = 0;
    if (mbedtls_base64_decode(data.data(), data.size(), &length, reinterpret_cast<const uint8_t *>(text), strlen(text))) return "bad_data";
    if (!SD.exists(kHome)) SD.mkdir(kHome);
    if (audio::isRecording()) return "busy";
    static String upload;  // Only what this upload began may grow.
    const uint32_t offset = in["off"] | 0u;
    if (offset ? path != upload || !SD.exists(path) : SD.exists(path)) return offset ? "bad_offset" : "exists";
    upload = path;
    File file = SD.open(path, offset ? FILE_APPEND : FILE_WRITE);
    if (!file) return "write_failed";
    if (offset != file.size()) return "bad_offset";
    if (file.write(data.data(), length) != length) return "write_failed";
    return nullptr;
  } else if (type == "fs.del") {
    if (!inHome(path)) return "read_only";
    if (audio::isRecording()) return "busy";
    if (!SD.exists(path)) return "not_found";
    if (!SD.remove(path)) return "write_failed";
    return nullptr;
  } else {
    return "unknown_type";
  }
  replied = true;
  ble_link::send(doc);
  return nullptr;
}
}  // namespace storage
#endif
