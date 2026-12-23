#include "usb_role.h"

#include <Arduino.h>
#include <USB.h>
#include <tusb.h>
#include <esp_system.h>
#include <soc/rtc_cntl_reg.h>
#include <soc/usb_serial_jtag_reg.h>

#include "hid.h"

namespace usb_role {
namespace {
constexpr uint32_t kInputMagic = 0x4B424D31;
RTC_NOINIT_ATTR uint32_t request;  // Survives a restart, not a power cut.
bool input = false;
}  // namespace

void begin() {
  // Only a restart we asked for. After a crash the device is harmless and can be flashed.
  input = request == kInputMagic && esp_reset_reason() == ESP_RST_SW;
  request = 0;
  if (input) {
    hid::begin();
    USB.PID(0x0002);  // 0x1001 is the serial port, computers and the app tell the roles apart by this.
    USB.productName("EspUtils Input");
    USB.manufacturerName("EspUtils");
    USB.usbAttributes(TUSB_DESC_CONFIG_ATT_SELF_POWERED | TUSB_DESC_CONFIG_ATT_REMOTE_WAKEUP);
    USB.begin();
  } else {
    // A restart does not reset which controller owns the USB pins.
    CLEAR_PERI_REG_MASK(RTC_CNTL_USB_CONF_REG, RTC_CNTL_SW_HW_USB_PHY_SEL | RTC_CNTL_SW_USB_PHY_SEL | RTC_CNTL_USB_PAD_ENABLE);
    CLEAR_PERI_REG_MASK(USB_SERIAL_JTAG_CONF0_REG, USB_SERIAL_JTAG_PHY_SEL);
    SET_PERI_REG_MASK(USB_SERIAL_JTAG_CONF0_REG, USB_SERIAL_JTAG_USB_PAD_ENABLE);
  }
}

bool isInput() { return input; }

void restartAs(bool wantInput) {
  if (input) hid::end();
  request = wantInput ? kInputMagic : 0;
  esp_restart();
}
}  // namespace usb_role
