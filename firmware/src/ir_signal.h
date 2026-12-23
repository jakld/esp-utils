#pragma once
#include <ArduinoJson.h>

#include <memory>
#include <vector>

// A signal is carrier plus pulse timings; the app does all protocol encoding.
struct IrFrame {
  std::vector<uint32_t> once;    // µs, starts with a mark, alternating, ends with the gap.
  std::vector<uint32_t> repeat;  // Sent while held. Empty: `once` is repeated.
};

struct IrSignal {
  uint32_t carrierHz = 38000;
  float duty = 0.33f;
  uint8_t minRepeats = 0;       // Repeats that belong to every press (Sony expects three frames).
  std::vector<IrFrame> frames;  // Cycled per press, for protocols with a toggle bit.

  static std::shared_ptr<IrSignal> parse(JsonObjectConst in, const char *&error);
};
