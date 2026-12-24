#include "wifi_scan.h"

#include <WiFi.h>

#include "link.h"
#ifdef BOARD_T_EMBED
#include "screen.h"
#endif

namespace wifi_scan {
namespace {
bool running = false;
int request = -1;

void show(bool on) {
#ifdef BOARD_T_EMBED
  if (on) screen::setActivity(screen::Activity::kWifi);
  else screen::clearActivity(screen::Activity::kWifi);
#else
  (void)on;  // No display.
#endif
}

const char *security(wifi_auth_mode_t mode) {
  switch (mode) {
    case WIFI_AUTH_OPEN: return "open";
    case WIFI_AUTH_WEP: return "WEP";
    case WIFI_AUTH_WPA_PSK: return "WPA";
    case WIFI_AUTH_WPA2_PSK:
    case WIFI_AUTH_WPA_WPA2_PSK: return "WPA2";
    case WIFI_AUTH_WPA3_PSK:
    case WIFI_AUTH_WPA2_WPA3_PSK: return "WPA3";
    case WIFI_AUTH_OWE: return "OWE";
    default: return "EAP";
  }
}
}  // namespace

const char *start(int id) {
  if (running) return "busy";
  WiFi.persistent(false);
  // Shares the antenna with Bluetooth, so short looks at each channel keep the phone connected.
  if (!WiFi.mode(WIFI_STA) || WiFi.scanNetworks(true, true, false, 180) == WIFI_SCAN_FAILED) {
    WiFi.mode(WIFI_OFF);
    return "failed";
  }
  running = true;
  request = id;
  show(true);
  return nullptr;
}

void poll() {
  if (!running) return;
  const int count = WiFi.scanComplete();
  if (count == WIFI_SCAN_RUNNING) return;
  running = false;
  show(false);
  JsonDocument doc;
  doc["t"] = "wifi.nets";
  if (request >= 0) doc["id"] = request;
  auto nets = doc["nets"].to<JsonArray>();
  for (int i = 0; i < std::min(count, 40); i++) {  // Strongest first.
    auto net = nets.add<JsonObject>();
    net["ssid"] = WiFi.SSID(i);
    net["ch"] = WiFi.channel(i);
    net["rssi"] = WiFi.RSSI(i);
    net["sec"] = security(WiFi.encryptionType(i));
  }
  WiFi.scanDelete();
  WiFi.mode(WIFI_OFF);
  ble_link::send(doc);
}
}  // namespace wifi_scan
