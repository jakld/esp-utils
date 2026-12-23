#include <Arduino.h>
void setup() { Serial.begin(115200); rgbLedWrite(35, 0, 6, 4); }
void loop() { Serial.printf("preflight btn=%d up=%lu\n", digitalRead(41), millis()); delay(500); }
