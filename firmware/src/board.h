#pragma once
#include <driver/gpio.h>

// M5Stack AtomS3 Lite
namespace board {
constexpr const char *kName = "atoms3-lite";
constexpr gpio_num_t kIrTx = GPIO_NUM_4;
constexpr gpio_num_t kLoopback = GPIO_NUM_5;  // Bottom header, unconnected: self-tests without emitting light.
constexpr gpio_num_t kButton = GPIO_NUM_41;   // Active low.
constexpr gpio_num_t kLed = GPIO_NUM_35;      // One WS2812.
constexpr gpio_num_t kIrRx = GPIO_NUM_1;      // Grove white wire: IR_RX of the M5 Unit IR.
constexpr gpio_num_t kIrRxAlt = GPIO_NUM_2;   // Grove yellow wire.
}  // namespace board
