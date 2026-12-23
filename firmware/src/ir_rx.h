#pragma once
#include <driver/gpio.h>

#include <cstdint>

// Learning from an external demodulating receiver on the Grove port. The AtomS3 Lite itself can only send.
namespace ir_rx {
bool start(gpio_num_t pin, uint32_t timeoutMs);
void stop();
bool active();
void poll();
}  // namespace ir_rx
