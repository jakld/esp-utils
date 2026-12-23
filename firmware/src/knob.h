#pragma once
#ifdef BOARD_T_EMBED
// The rotary knob and the key on the side. The press of the knob is the device's button, see main.cpp.
namespace knob {
enum class Key : unsigned char { kNone, kShort, kLong };
void begin();
int takeSteps();  // Clicks since the last call, clockwise is positive.
Key takeKey();
}  // namespace knob
#endif
