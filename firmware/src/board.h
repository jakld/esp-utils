#pragma once
#include <driver/gpio.h>

#ifdef BOARD_T_EMBED
// LilyGO T-Embed CC1101 Plus
namespace board {
constexpr const char *kName = "t-embed-cc1101";
constexpr uint8_t kKind = 2;  // In the Bluetooth advertisement.
constexpr gpio_num_t kIrTx = GPIO_NUM_2;
constexpr gpio_num_t kLoopback = GPIO_NUM_38;  // GDO2 of the CC1101, which is told to leave it alone.
constexpr gpio_num_t kButton = GPIO_NUM_0;     // Press of the knob, active low. Held at a reset: flash mode.
constexpr gpio_num_t kLed = GPIO_NUM_14;       // WS2812 around the knob.
constexpr int kLedCount = 8;
constexpr gpio_num_t kIrRx = GPIO_NUM_1;       // Built in.
constexpr gpio_num_t kIrRxAlt = GPIO_NUM_1;

constexpr gpio_num_t kSideKey = GPIO_NUM_6;  // Active low.
constexpr gpio_num_t kKnobA = GPIO_NUM_4;
constexpr gpio_num_t kKnobB = GPIO_NUM_5;
constexpr gpio_num_t kPower = GPIO_NUM_15;  // High: LEDs and CC1101 have power.
constexpr gpio_num_t kSda = GPIO_NUM_8;
constexpr gpio_num_t kScl = GPIO_NUM_18;

// One SPI bus for display, card and both radios. See bus.h.
constexpr gpio_num_t kSck = GPIO_NUM_11;
constexpr gpio_num_t kMosi = GPIO_NUM_9;
constexpr gpio_num_t kMiso = GPIO_NUM_10;
constexpr gpio_num_t kLcdCs = GPIO_NUM_41;
constexpr gpio_num_t kLcdDc = GPIO_NUM_16;
constexpr gpio_num_t kLcdLight = GPIO_NUM_21;
constexpr gpio_num_t kSdCs = GPIO_NUM_13;
constexpr gpio_num_t kSubCs = GPIO_NUM_12;
constexpr gpio_num_t kSubData = GPIO_NUM_3;   // GDO0
constexpr gpio_num_t kSubSwitch1 = GPIO_NUM_47;
constexpr gpio_num_t kSubSwitch0 = GPIO_NUM_48;
constexpr gpio_num_t kNrfCs = GPIO_NUM_44;
constexpr gpio_num_t kNrfCe = GPIO_NUM_43;

constexpr gpio_num_t kNfcIrq = GPIO_NUM_17;
constexpr gpio_num_t kNfcReset = GPIO_NUM_45;  // Low: powered down.

constexpr gpio_num_t kSpeakerBclk = GPIO_NUM_46;
constexpr gpio_num_t kSpeakerWs = GPIO_NUM_40;
constexpr gpio_num_t kSpeakerData = GPIO_NUM_7;
constexpr gpio_num_t kMicData = GPIO_NUM_42;
constexpr gpio_num_t kMicClock = GPIO_NUM_39;
}  // namespace board
#else
// M5Stack AtomS3 Lite
namespace board {
constexpr const char *kName = "atoms3-lite";
constexpr uint8_t kKind = 1;
#ifdef IR_DRY_RUN
constexpr gpio_num_t kIrTx = GPIO_NUM_6;  // Unconnected: test the app without switching anything in the room.
#else
constexpr gpio_num_t kIrTx = GPIO_NUM_4;
#endif
constexpr gpio_num_t kLoopback = GPIO_NUM_5;  // Bottom header, unconnected: self-tests without emitting light.
constexpr gpio_num_t kButton = GPIO_NUM_41;   // Active low.
constexpr gpio_num_t kLed = GPIO_NUM_35;      // One WS2812.
constexpr int kLedCount = 1;
constexpr gpio_num_t kIrRx = GPIO_NUM_1;      // Grove white wire: IR_RX of the M5 Unit IR.
constexpr gpio_num_t kIrRxAlt = GPIO_NUM_2;   // Grove yellow wire.
}  // namespace board
#endif
