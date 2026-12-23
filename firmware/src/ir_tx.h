#pragma once
#include <driver/gpio.h>

#include "ir_signal.h"

// Sends signals from its own task, so USB and button handling never wait for a frame.
namespace ir_tx {
enum class Source : uint8_t { kApp, kButton };

void begin();
// Sends once, then repeats until release() if `hold` is set. A new press ends the previous hold.
bool press(std::shared_ptr<const IrSignal> signal, Source source, bool hold);
void release(Source source);  // Ends the hold if it came from `source`, a newer one of the other side goes on.
void releaseAll();
void keepAlive();  // The app must call this while holding, a lost connection then ends the hold.

// Sends on `pin` with internal loopback and returns what the receiver saw. Blocks.
std::vector<uint32_t> loopback(const IrSignal &signal, gpio_num_t pin);
// Emulates an attached demodulating receiver on `pin`: open drain, active low, no carrier.
void emulateReceiver(const std::vector<uint32_t> &timings, gpio_num_t pin);
}  // namespace ir_tx
