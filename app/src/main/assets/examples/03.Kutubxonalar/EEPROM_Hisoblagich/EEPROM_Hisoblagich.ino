// EEPROM: plata har yoqilganda hisoblagich oshadi, tok o'chsa ham saqlanadi
#include <EEPROM.h>

void setup() {
  Serial.begin(9600);
  byte n = EEPROM.read(0);
  n++;
  EEPROM.write(0, n);
  Serial.print("Plata ");
  Serial.print(n);
  Serial.println("-marta yoqildi");
}

void loop() {}
