#pragma once
#ifdef BOARD_T_EMBED
#include <Arduino.h>
#include <SPI.h>
#include <Wire.h>

// Display, card and radios share one SPI bus. Whoever talks on it holds a Guard.
namespace bus {
void begin();
class Guard {
 public:
  Guard();
  ~Guard();
  Guard(const Guard &) = delete;
};
// The same for charger, fuel gauge and NFC on the I2C bus: a request and reading its answer belong together.
class Wires {
 public:
  Wires();
  ~Wires();
  Wires(const Wires &) = delete;
};
}  // namespace bus
#endif
