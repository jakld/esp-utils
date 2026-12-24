#include "bus.h"
#ifdef BOARD_T_EMBED
#include "board.h"

namespace bus {
namespace {
SemaphoreHandle_t lock, wires;
}

void begin() {
  lock = xSemaphoreCreateRecursiveMutex();
  wires = xSemaphoreCreateRecursiveMutex();
  // Sleeping froze these.
  gpio_deep_sleep_hold_dis();
  for (gpio_num_t pin : {board::kPower, board::kNfcReset, board::kLcdLight}) gpio_hold_dis(pin);
  // Before the first byte: every chip that is not meant must stay out of it.
  for (gpio_num_t cs : {board::kLcdCs, board::kSdCs, board::kSubCs, board::kNrfCs}) {
    pinMode(cs, OUTPUT);
    digitalWrite(cs, HIGH);
  }
  pinMode(board::kNrfCe, OUTPUT);
  digitalWrite(board::kNrfCe, LOW);
  pinMode(board::kPower, OUTPUT);
  digitalWrite(board::kPower, HIGH);
  delay(10);
  SPI.begin(board::kSck, board::kMiso, board::kMosi, -1);
  Wire.setBufferSize(300);  // Frames of the NFC chip are longer than the default.
  // All three chips on it can do this. A phone that reads the emulated tag does not wait for a slow bus.
  Wire.begin(board::kSda, board::kScl, 400000);
}

Guard::Guard() { xSemaphoreTakeRecursive(lock, portMAX_DELAY); }
Guard::~Guard() { xSemaphoreGiveRecursive(lock); }
Wires::Wires() { xSemaphoreTakeRecursive(wires, portMAX_DELAY); }
Wires::~Wires() { xSemaphoreGiveRecursive(wires); }
}  // namespace bus
#endif
