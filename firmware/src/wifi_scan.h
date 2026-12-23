#pragma once
#ifdef BOARD_T_EMBED
// Lists the Wi-Fi networks around. Never joins one.
namespace wifi_scan {
const char *start(int id);
void poll();
}  // namespace wifi_scan
#endif
