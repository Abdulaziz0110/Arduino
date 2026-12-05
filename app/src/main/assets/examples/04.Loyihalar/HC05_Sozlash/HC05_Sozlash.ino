/*
  HC-05 SOZLASH  -  Bluetooth nomini va parolini almashtirish (bir marta ishlatiladi)
  ==================================================================================
  Kerak:
    HC-05 TXD -> D10,  HC-05 RXD -> D11 (bo'luvchi orqali),  VCC -> 5V,  GND -> GND
    HC-05 EN  -> Nano 3V3   (faqat sozlash paytida!)

  Tartib:
    1. Shu sketchni yuklang.
    2. USB kabelni telefondan chiqaring. EN simini 3V3 ga ulang. Kabelni qayta ulang.
       HC-05 chirog'i SEKIN (2 soniyada bir) miltillashi kerak - bu sozlash rejimi.
    3. Serial monitorni 9600 da oching. Natija o'zi chiqadi.
    4. EN simini olib tashlang, QoriqchiSeyf ni qayta yuklang, kabelni chiqarib qayta ulang.
    5. Telefonda eski "HC-05" ni "Unutish" qiling, yangi nom bilan qayta juftlang.

  Monitorga o'zingiz ham AT buyruq yozishingiz mumkin (masalan: AT+NAME?).
*/

#include <SoftwareSerial.h>

// ---- shu ikki qatorni xohlaganingizcha o'zgartiring ----
const char NEW_NAME[] = "QoriqchiSeyf";   // bo'sh joysiz, lotin harflari
const char NEW_PIN[]  = "2580";           // 4 ta raqam
// --------------------------------------------------------

SoftwareSerial bt(10, 11);   // RX, TX
char resp[64];

// Buyruq yuboradi, javobni resp ga yozadi. OK kelsa true.
bool at(const char* cmd) {
  while (bt.available()) bt.read();
  bt.print(cmd); bt.print("\r\n");
  Serial.print(F(">> ")); Serial.println(cmd);
  byte n = 0;
  unsigned long t0 = millis();
  while (millis() - t0 < 1500UL) {
    while (bt.available()) {
      char c = (char)bt.read();
      if (c == '\r') continue;
      if (n < sizeof(resp) - 1) resp[n++] = c;
      resp[n] = 0;
      t0 = millis() - 1200UL;   // javob kela boshladi: yana 0,3 s kutamiz
    }
  }
  resp[n] = 0;
  for (byte i = 0; i < n; i++) if (resp[i] == '\n') resp[i] = ' ';
  Serial.print(F("<< ")); Serial.println(n ? resp : "(javob yo'q)");
  return strstr(resp, "OK") != 0;
}

// Ba'zi HC-05 versiyalari qiymatni qo'shtirnoqda kutadi - ikkalasini ham sinaymiz
bool setValue(const char* key, const char* val) {
  char cmd[40];
  snprintf(cmd, sizeof(cmd), "AT+%s=%s", key, val);
  if (at(cmd)) return true;
  snprintf(cmd, sizeof(cmd), "AT+%s=\"%s\"", key, val);
  return at(cmd);
}

void setup() {
  Serial.begin(9600);
  bt.begin(38400);            // HC-05 sozlash rejimi doim 38400 da ishlaydi
  delay(1200);
  Serial.println(F("=== HC-05 SOZLASH ==="));

  if (!at("AT") && !at("AT")) {
    Serial.println(F("HC-05 javob bermadi. Tekshiring:"));
    Serial.println(F(" 1) EN simi 3V3 da, kabel qayta ulangan, chiroq SEKIN miltillaydi"));
    Serial.println(F(" 2) RXD simi D11 ga (bo'luvchi orqali), TXD simi D10 ga"));
    return;
  }
  bool okName = setValue("NAME", NEW_NAME);
  bool okPin  = setValue("PSWD", NEW_PIN);
  bool okUart = at("AT+UART=9600,0,0");   // seyf dasturi 9600 da gaplashadi
  at("AT+NAME?");
  at("AT+PSWD?");
  at("AT+UART?");

  Serial.println();
  Serial.print(F("Nom:    ")); Serial.println(okName ? F("almashdi") : F("XATO"));
  Serial.print(F("Parol:  ")); Serial.println(okPin ? F("almashdi") : F("XATO"));
  Serial.print(F("Tezlik: ")); Serial.println(okUart ? F("9600") : F("XATO"));
  if (okName && okPin && okUart) {
    Serial.println(F("TAYYOR! Endi EN simini oling va QoriqchiSeyf ni qayta yuklang."));
    Serial.print(F("Telefonda nom: ")); Serial.print(NEW_NAME);
    Serial.print(F(", parol: ")); Serial.println(NEW_PIN);
  }
}

// Monitor <-> HC-05 ko'prigi: qo'lda AT buyruqlar yuborish uchun
char line[40]; byte len = 0;
void loop() {
  while (Serial.available()) {
    char c = (char)Serial.read();
    if (c == '\n' || c == '\r') { if (len) { line[len] = 0; at(line); len = 0; } }
    else if (len < sizeof(line) - 1) line[len++] = c;
  }
}
