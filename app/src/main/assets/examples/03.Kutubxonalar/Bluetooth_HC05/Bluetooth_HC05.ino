// HC-05: TXD -> D10, RXD -> D11 (bo'luvchi rezistor orqali), VCC -> 5V, GND -> GND
// Telefondan kelgan har bir harf Serial monitorda chiqadi va aksincha.
#include <SoftwareSerial.h>

SoftwareSerial bt(10, 11);   // RX, TX

void setup() {
  Serial.begin(9600);
  bt.begin(9600);
  Serial.println("Bluetooth tayyor");
}

void loop() {
  if (bt.available()) Serial.write(bt.read());
  if (Serial.available()) bt.write(Serial.read());
}
