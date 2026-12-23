#pragma once
#ifdef BOARD_T_EMBED
#include <ArduinoJson.h>

// Shows how busy the 2.4 GHz band is, with the nRF24L01+. Only measures strength, receives no content.
namespace nrf24 {
void begin();
bool present();
const char *scan(JsonObjectConst in);
void stop();
}  // namespace nrf24
#endif
