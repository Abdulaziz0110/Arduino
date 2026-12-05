/*
  QO'RIQCHI SEYF  v9  -  kodli aqlli seyf + voltmetr (Arduino Nano + HC-05)
  ===============================================================
  Ulanishlar:
    A7      - BURAGICH o'rta oyog'i (chetkilari 5V va GND)
    A0      - SARIQ knopka, ikkinchi oyog'i GND
    D4      - KO'K knopka, ikkinchi oyog'i GND  (A2 ham ishlaydi)
    A1      - ESHIK sezgichi: knopka yoki qizil o'chirgich, ikkinchi oyog'i GND.
              Kontakt ulangan = eshik YOPIQ. Ulanmagan bo'lsa - funksiya o'zi o'chiq turadi.
    D12,D7,D5 - 3 ta yashil LED,  D8,D13,D6 - 3 ta qizil LED
    D9      - dinamik (T1 orqali),  A4 - oq chiroqlar (T2),  A3 - vibromotor (T3)
    D10     - HC-05 TXD  (telefon -> seyf)
    D11     - HC-05 RXD  (seyf -> telefon), bo'luvchi orqali: D11 -[ko'k R]- RXD -[bej R]- GND
    D2      - HC-05 STATE (telefon ulanganini bilish)
    A5      - VOLTMETR: bej rezistor orqali batareya (+). Batareya (-) -> GND.  0..5 V gacha!

  Ishlatish:
    * Buragich: 1..7 (do..si), SARIQ - raqamni kiritish. 3 ta raqam = kod (boshlang'ich 3-5-1).
    * To'g'ri kod -> OCHILADI. Ochiq paytda SARIQ yoki eshikni yopish -> YOPILADI.
    * 3 marta xato -> SIRENA 30 s.
    * KO'K: sirenada - o'chiradi; yopiq: qisqa - chiroqlar, 2 s - qo'riqlash;
            ochiq: qisqa - qo'riqlash, 2 s - yangi kod.
    * Eshik kodsiz ochilsa: qo'riqlash yoqiq - SIRENA, o'chiq - ogohlantirish.
    * AVTO: eshik yopiq seyf 60 s tinch tursa qo'riqlash o'zi yoqiladi.
    * XAVF KODI: kodning oxirgi raqamiga +1 (351 -> 352). Seyf ochiladi, telefonga yashirin xabar.
    * VOLT: batareya kuchlanishi va holati.  STAT: hisoblagichlar.
*/

#include <SoftwareSerial.h>
#include <EEPROM.h>

// ---------------- oyoqlar ----------------
const byte PIN_POT = A7;       // buragich
const byte PIN_BT_STATE = 2;   // HC-05 STATE: telefon ulanganda HIGH
const byte PIN_BTN_OK = A0;    // sariq
const byte PIN_BTN_ARM = A2;   // ko'k
const byte PIN_BTN_ARM2 = 4;   // ko'k (zaxira oyoq: A2 ishlamasa simni D4 ga ulang)
const byte PIN_SPK = 9;        // T1
const byte PIN_LIGHT = A4;     // T2
const byte PIN_VIB = A3;       // T3
const byte PIN_DOOR = A1;      // eshik sezgichi (knopka/o'chirgich -> GND)
const byte PIN_VOLT = A5;      // voltmetr kirishi
const byte GREEN[3] = {12, 7, 5};   // kod terilganda ketma-ket yonadi: 1-raqam D12, 2-raqam D7, 3-raqam D5
const byte RED[3]   = {8, 13, 6};   // xato urinishlar soni

SoftwareSerial bt(10, 11);

// ---------------- sozlamalar ----------------
const int POT_HYST = 14;
const int POT_ZONES = 21;   // 3 aylanish x 7 raqam
const byte DIGITS = 7;      // raqamlar 1..7 (do..si)
const byte CODE_LEN = 3;
const byte EE_MAGIC = 0x5A;
const unsigned long OPEN_MS     = 20000UL;
const unsigned long LOCKOUT_MS  = 30000UL;
const unsigned long ALARM_MAXMS = 60000UL;
const unsigned long LONG_MS     = 2000UL;

enum State { LOCKED, OPEN, ALARM, SETCODE };
enum AlarmWhy { WHY_NONE, WHY_DOOR, WHY_WRONG, WHY_PHONE };

byte secret[CODE_LEN] = {3, 5, 1};
byte entered[CODE_LEN];
byte pos = 0;
byte wrongCount = 0;
State state = LOCKED;
AlarmWhy alarmWhy = WHY_NONE;
bool armed = false;
bool ledsOn = true;   // oddiy holatdagi chiroqlar animatsiyasi
bool autoArm = true;  // AVTO qo'riqlash
unsigned long quietSince = 0;  // seyf yopiq va tinch turgan vaqt boshi
unsigned long stateTime = 0;

int digitNow = 0;


char lineBt[24];  byte lenBt = 0;
char lineUsb[24]; byte lenUsb = 0;

// knopka holati (bu yerda turishi shart: Arduino IDE funksiyalardan oldin ko'rishi kerak)
struct Btn { byte pin; bool raw; bool stable; unsigned long changeAt; unsigned long downAt; bool longDone; };
Btn bOk  = {PIN_BTN_OK,  HIGH, HIGH, 0, 0, false};
Btn bArm = {PIN_BTN_ARM, HIGH, HIGH, 0, 0, false};

// ---------------- chiqish ----------------
void out(const __FlashStringHelper* s) { bt.println(s); Serial.println(s); }
void outNum(const __FlashStringHelper* s, int v) {
  bt.print(s); bt.println(v);
  Serial.print(s); Serial.println(v);
}

// ---------------- voqealar jurnali (oxirgi 8 ta) ----------------
enum Ev { EV_OPEN, EV_CLOSE, EV_WRONG, EV_ALARM_DOOR, EV_ALARM_WRONG, EV_ALARM_PHONE, EV_ARM, EV_DISARM, EV_NEWCODE, EV_DOOR_FORCED, EV_DURESS, EV_AUTOARM };
byte logEv[8]; unsigned long logT[8]; byte logN = 0, logHead = 0;
void logAdd(byte e) { logEv[logHead] = e; logT[logHead] = millis() / 1000UL; logHead = (logHead + 1) % 8; if (logN < 8) logN++; }
void printLog() {
  if (logN == 0) { out(F("Jurnal bo'sh")); return; }
  out(F("--- Jurnal (soniya: voqea) ---"));
  for (byte k = 0; k < logN; k++) {
    byte i = (byte)((logHead + 8 - logN + k) % 8);
    bt.print(logT[i]); bt.print(F(" s: ")); Serial.print(logT[i]); Serial.print(F(" s: "));
    switch (logEv[i]) {
      case EV_OPEN:        out(F("seyf ochildi")); break;
      case EV_CLOSE:       out(F("seyf yopildi")); break;
      case EV_WRONG:       out(F("XATO kod")); break;
      case EV_ALARM_DOOR:  out(F("SIRENA: eshik kodsiz ochildi")); break;
      case EV_ALARM_WRONG: out(F("SIRENA: 3 marta xato")); break;
      case EV_ALARM_PHONE: out(F("SIRENA: telefondan")); break;
      case EV_ARM:         out(F("qo'riqlash yoqildi")); break;
      case EV_DISARM:      out(F("qo'riqlash o'chirildi")); break;
      case EV_NEWCODE:     out(F("yangi kod saqlandi")); break;
      case EV_DOOR_FORCED: out(F("eshik KODSIZ ochildi")); break;
      case EV_DURESS:      out(F("XAVF KODI bilan ochildi")); break;
      case EV_AUTOARM:     out(F("qo'riqlash o'zi yoqildi (AVTO)")); break;
    }
  }
}

// ---------------- ovoz va chiroqlar ----------------
void beep(unsigned int f, unsigned int ms) { tone(PIN_SPK, f, ms); delay(ms + 12); }
void click() { tone(PIN_SPK, 3000, 35); }
// Har raqamning o'z notasi
// 1=do 2=re 3=mi 4=fa 5=sol 6=lya 7=si
const unsigned int DIGIT_NOTE[7] = {1047, 1175, 1319, 1397, 1568, 1760, 1976};
void digitSound(int d) { tone(PIN_SPK, DIGIT_NOTE[d - 1], 90); }

const byte LINE[5] = {12, 7, 5, 6, 8};   // skaner tartibi (chapdan o'ngga)
void setLed(byte pin, byte lvl) { digitalWrite(pin, lvl ? HIGH : LOW); }
void greens(byte n) { for (byte i = 0; i < 3; i++) setLed(GREEN[i], i < n ? 31 : 0); }
void reds(byte n)   { for (byte i = 0; i < 3; i++) setLed(RED[i],   i < n ? 31 : 0); }
unsigned long lastInput = 0;
void line5(byte mask) { for (byte i = 0; i < 5; i++) digitalWrite(LINE[i], ((mask >> i) & 1) ? HIGH : LOW); }
void light(bool on) { digitalWrite(PIN_LIGHT, on ? HIGH : LOW); }
void vib(bool on)   { digitalWrite(PIN_VIB, on ? HIGH : LOW); }
void buzz(unsigned int ms) { vib(true); delay(ms); vib(false); }

void melodyStart() {
  const unsigned int n[] = {1047, 1319, 1568};
  for (byte i = 0; i < 3; i++) { greens(i + 1); beep(n[i], 110); }
  for (byte i = 0; i < 3; i++) { reds(i + 1); delay(70); }
  greens(0); reds(0);
}
void melodyOpen() {
  const unsigned int n[] = {1047, 1319, 1568, 2093, 1568, 2093};
  const unsigned int d[] = {110, 110, 110, 220, 110, 300};
  for (byte i = 0; i < 6; i++) { greens((i % 3) + 1); beep(n[i], d[i]); }
}
void melodyWrong() { beep(880, 180); beep(587, 320); }
void melodySaved() { beep(2093, 90); beep(2637, 90); beep(3136, 160); }

// ---------------- EEPROM ----------------
void loadCode() {
  if (EEPROM.read(0) != EE_MAGIC) return;
  for (byte i = 0; i < CODE_LEN; i++) if (EEPROM.read(1 + i) < 1 || EEPROM.read(1 + i) > 7) return;
  for (byte i = 0; i < CODE_LEN; i++) secret[i] = EEPROM.read(1 + i);
}
void saveCode();
// EEPROM: 0 belgi, 1..3 kod, 8..13 hisoblagichlar, 14 AVTO
const int EE_STAT = 8;   // 3 ta 16 bitli son: ochilish, xato, sirena
const int EE_AUTO = 14;
unsigned int statGet(byte i) { return (unsigned int)EEPROM.read(EE_STAT + 2 * i) | ((unsigned int)EEPROM.read(EE_STAT + 2 * i + 1) << 8); }
const int EE_V9 = 15;  const byte V9_MAGIC = 0xA9;
void statInc(byte i) {
  if (EEPROM.read(EE_V9) != V9_MAGIC) return;
  unsigned int v = statGet(i);
  if (v < 65535U) v++;
  EEPROM.update(EE_STAT + 2 * i, (byte)(v & 0xFF));
  EEPROM.update(EE_STAT + 2 * i + 1, (byte)(v >> 8));
}
void eeInit() {
  if (EEPROM.read(EE_V9) == V9_MAGIC) return;
  // birinchi marta v9: eski kod saqlangan bo'lsa tegmaymiz, hisoblagichlarni nollaymiz
  if (EEPROM.read(0) != EE_MAGIC) saveCode();
  for (byte i = 0; i < 6; i++) EEPROM.update(EE_STAT + i, 0);
  EEPROM.update(EE_AUTO, 1);
  EEPROM.update(EE_V9, V9_MAGIC);
}
void saveCode() {
  EEPROM.update(0, EE_MAGIC);
  for (byte i = 0; i < CODE_LEN; i++) EEPROM.update(1 + i, secret[i]);
}

// ---------------- enkoder ----------------
// Buragich: to'liq burilish 21 bo'lak = 3 marta 1..7 (tezroq terish uchun).
// O'ngga burasa raqam oshadi. Chegarada titramasligi uchun bo'lak faqat
// o'rtasidan yetarlicha uzoqlashganda almashadi.
int potDigit() {
  static int cur = -1;                 // qabul qilingan bo'lak
  static int cand = -1;                // yangi bo'lak nomzodi
  static unsigned long candAt = 0;
  long sum = 0;
  for (byte i = 0; i < 8; i++) sum += analogRead(PIN_POT);
  int v = 1023 - (int)(sum / 8);                 // o'ngga burasa oshadi
  int z = (int)((long)v * POT_ZONES / 1024);
  if (cur < 0) { cur = z; cand = z; return cur % DIGITS + 1; }
  if (z != cur) {
    int center = (int)(((long)cur * 1024 + 512) / POT_ZONES);
    if (abs(v - center) <= 512 / POT_ZONES + POT_HYST) z = cur;   // chegarada - o'zgarmaydi
  }
  if (z == cur) { cand = cur; return cur % DIGITS + 1; }
  unsigned long now = millis();
  if (z != cand) { cand = z; candAt = now; }                      // yangi nomzod - kutamiz
  unsigned long need = (abs(z - cur) == 1) ? 60UL : 200UL;         // sakrash bo'lsa uzoqroq kutamiz
  if (now - candAt >= need) cur = z;                               // barqaror bo'lsa - qabul
  return cur % DIGITS + 1;
}


// ---------------- eshik sezgichi ----------------
// Kontakt ulangan (LOW) = eshik yopiq. Sezgich ulanmagan bo'lsa pin doim HIGH bo'ladi,
// shuning uchun funksiya faqat bir marta "yopiq" ko'rilgandan keyin ishga tushadi.
bool doorPresent = false;   // sezgich bormi (kamida 1 marta yopiq ko'rilgan)
bool doorClosed = false;    // barqaror holat
bool doorRaw = false;
unsigned long doorChangeAt = 0;
unsigned long doorClosedAt = 0;
const char NOTE_NAME[7][4] = {"do", "re", "mi", "fa", "sol", "lya", "si"};

void outDigit(int d) {
  bt.print(F("Raqam: ")); bt.print(d); bt.print(F(" (")); bt.print(NOTE_NAME[d - 1]); bt.println(F(")"));
  Serial.print(F("Raqam: ")); Serial.print(d); Serial.print(F(" (")); Serial.print(NOTE_NAME[d - 1]); Serial.println(F(")"));
}
void outTime(const __FlashStringHelper* s, unsigned long sec) {
  bt.print(s); Serial.print(s);
  unsigned long m = sec / 60UL, ss = sec % 60UL;
  bt.print(m); bt.print(F(" daq ")); bt.print(ss); bt.println(F(" s"));
  Serial.print(m); Serial.print(F(" daq ")); Serial.print(ss); Serial.println(F(" s"));
}

// ---------------- voltmetr ----------------
// Nano'ning ichki 1,1 V tayanchi bilan haqiqiy 5V ni o'lchaymiz (USB kuchlanishi 4,6..5,2 V bo'lishi mumkin)
long readVccMv() {
  ADMUX = _BV(REFS0) | _BV(MUX3) | _BV(MUX2) | _BV(MUX1);
  delay(3);
  ADCSRA |= _BV(ADSC); while (bit_is_set(ADCSRA, ADSC)) {}
  ADCSRA |= _BV(ADSC); while (bit_is_set(ADCSRA, ADSC)) {}
  unsigned int r = ADC;
  if (r == 0) return 5000;
  return 1125300L / r;            // 1,1 V * 1023 * 1000
}
void outMv(const __FlashStringHelper* s, long mv) {
  char buf[24];
  snprintf(buf, sizeof(buf), "%ld.%02ld V", mv / 1000, (mv % 1000) / 10);
  bt.print(s); bt.println(buf); Serial.print(s); Serial.println(buf);
}
// -1 = hech narsa ulanmagan
long readVoltMv(long vcc) {
  pinMode(PIN_VOLT, INPUT_PULLUP);                 // ulanmagan bo'lsa pin 5V ga ko'tariladi
  delay(5);
  long a = 0;
  for (byte i = 0; i < 8; i++) a += analogRead(PIN_VOLT);
  pinMode(PIN_VOLT, INPUT);
  delay(5);
  long b = 0;
  for (byte i = 0; i < 16; i++) b += analogRead(PIN_VOLT);
  long ra = a / 8, rb = b / 16;
  if (ra > 1000 && rb > 1000) return -1;           // hech narsa yo'q (yoki 5V va undan yuqori)
  if (ra - rb > 40 || rb - ra > 40) return -1;     // pin osilib turibdi: tortish bilan qiymat o'zgardi
  return b * vcc / (16L * 1023L);
}
void voltCmd(byte k) {   // k=1: to'g'ridan-to'g'ri (5V gacha), k=2: 2 ta bir xil rezistorli bo'luvchi (10V gacha)
  long vcc = readVccMv();
  outMv(F("Nano 5V (USB): "), vcc);
  long sum = 0; byte n = 0;
  for (byte i = 0; i < 5; i++) {
    long v = readVoltMv(vcc);
    if (v < 0 && k == 2) v = 0;
    if (v < 0) { out(F("A5 ga batareya ulanmagan (yoki 5V dan yuqori). Batareya (+) -> bej rezistor -> A5, (-) -> GND")); return; }
    sum += v; n++; delay(150);
  }
  long v = sum / n * k;
  outMv(F("Kuchlanish: "), v);
  if (k == 2) {
    if (v >= 10000) out(F("10 V ga yaqin - chegara! Bundan yuqorisini ULAMANG"));
    else if (v >= 9000) out(F("9V batareya: YANGI"));
    else if (v >= 8000) out(F("9V batareya: yaxshi"));
    else if (v >= 7000) out(F("9V batareya: kam qolgan"));
    else if (v >= 5000) out(F("9V batareya: tugagan, almashtiring"));
    else if (v >= 300)  out(F("5 V dan past: bunday kichik kuchlanishni VOLT bilan o'lchang (bo'luvchisiz)"));
    else out(F("Kuchlanish yo'q (0 V) - batareya ulanmaganmi?"));
    return;
  }
  // Li-ion / LiPo (18650, telefon batareyasi) uchun baho
  if (v >= 4500) out(F("4,5 V dan yuqori: Li-ion emas. 5V dan yuqorisini ULAMANG!"));
  else if (v >= 4100) out(F("Li-ion: TO'LA (100%)"));
  else if (v >= 3850) out(F("Li-ion: yaxshi (~70%)"));
  else if (v >= 3650) out(F("Li-ion: o'rtacha (~40%)"));
  else if (v >= 3400) out(F("Li-ion: kam (~10%), zaryadlang"));
  else if (v >= 3000) out(F("Li-ion: BO'SH, darrov zaryadlang"));
  else if (v >= 2500) out(F("Li-ion: juda chuqur bo'shagan - ehtiyot bo'ling, zaryadlaganda qizisa to'xtating"));
  else if (v >= 300)  out(F("Li-ion: O'LIK yoki boshqa turdagi batareya. Li-ion bo'lsa zaryadlamang!"));
  else out(F("Kuchlanish yo'q (0 V)"));
}
void statCmd() {
  outNum(F("Ochilgan: "), (int)statGet(0));
  outNum(F("Xato kod: "), (int)statGet(1));
  outNum(F("Sirena:   "), (int)statGet(2));
  out(autoArm ? F("AVTO qo'riqlash: YOQIQ") : F("AVTO qo'riqlash: O'CHIQ"));
}

// ---------------- holatlar ----------------
void printStatus() {
  switch (state) {
    case LOCKED:  out(F("HOLAT: YOPIQ")); break;
    case OPEN:    out(F("HOLAT: OCHIQ")); break;
    case ALARM:   out(F("HOLAT: SIRENA!")); break;
    case SETCODE: out(F("HOLAT: YANGI KOD")); break;
  }
  out(armed ? F("Qo'riqlash: YOQILGAN") : F("Qo'riqlash: O'CHIQ"));
  if (!doorPresent) out(F("Eshik sezgichi: ulanmagan (A1)"));
  else out(doorClosed ? F("Eshik: YOPIQ") : F("Eshik: OCHIQ"));
  outNum(F("Xato urinishlar: "), wrongCount);
  out(autoArm ? F("AVTO qo'riqlash: YOQIQ") : F("AVTO qo'riqlash: O'CHIQ"));
  out(ledsOn ? F("Chiroqlar animatsiyasi: YONIQ") : F("Chiroqlar animatsiyasi: O'CHIQ"));
  outTime(F("Ishlayapti: "), millis() / 1000UL);
}

void goLocked() {
  state = LOCKED; stateTime = millis(); pos = 0;
  noTone(PIN_SPK); vib(false); light(false); greens(0); reds(wrongCount);
  beep(600, 70);
  out(F("Seyf YOPILDI"));
  logAdd(EV_CLOSE);
}

void goOpen() {
  state = OPEN; stateTime = millis(); wrongCount = 0; pos = 0;
  alarmWhy = WHY_NONE; noTone(PIN_SPK); vib(false); reds(0);
  light(true);
  out(F("Seyf OCHILDI"));
  logAdd(EV_OPEN);
  statInc(0);
  melodyOpen();
  greens(3);
}

void goAlarm(AlarmWhy why) {
  if (state == ALARM) return;
  state = ALARM; alarmWhy = why; stateTime = millis(); pos = 0;
  greens(0);
  vib(true);
  statInc(2);
  if (why == WHY_DOOR) { out(F("DIQQAT! ESHIK KODSIZ OCHILDI - SIRENA!")); logAdd(EV_ALARM_DOOR); }
  else if (why == WHY_PHONE) { out(F("TELEFONDAN SIRENA YOQILDI!")); logAdd(EV_ALARM_PHONE); }
  else { out(F("DIQQAT! 3 marta xato kod - SIRENA!")); logAdd(EV_ALARM_WRONG); }
}

void stopAlarmTimeout() {
  noTone(PIN_SPK); vib(false); light(false); reds(0);
  wrongCount = 0;
  out(F("Sirena vaqti tugadi"));
  state = LOCKED; stateTime = millis(); pos = 0;
}

void setArmed(bool on) {
  if (on == armed) return;
  if (on) {
    out(F("Qo'riqlash 3 soniyadan keyin yoqiladi..."));
    for (byte i = 0; i < 3; i++) { greens(3 - i); beep(1500, 80); delay(900); }
    greens(0);
    armed = true;
    beep(2000, 60); beep(2600, 120);
    out(F("Qo'riqlash YOQILDI"));
    logAdd(EV_ARM);
  } else {
    armed = false;
    beep(2600, 60); beep(2000, 120);
    out(F("Qo'riqlash O'CHIRILDI"));
    logAdd(EV_DISARM);
  }
}

void wrongAttempt() {
  wrongCount++;
  pos = 0;
  reds(wrongCount > 3 ? 3 : wrongCount);
  outNum(F("Xato kod! Urinish: "), wrongCount);
  logAdd(EV_WRONG);
  statInc(1);
  vib(true);
  melodyWrong();
  lastInput = millis();
  vib(false);
  greens(0);
  if (wrongCount >= 3) goAlarm(WHY_WRONG);
}

void finishCode(const byte* c) {
  if (state == SETCODE) {
    for (byte i = 0; i < CODE_LEN; i++) secret[i] = c[i];
    saveCode();
    out(F("Yangi kod saqlandi")); logAdd(EV_NEWCODE);
    melodySaved();
    state = OPEN; stateTime = millis(); greens(3);
    return;
  }
  bool ok = true, duress = true;
  for (byte i = 0; i < CODE_LEN; i++) {
    if (c[i] != secret[i]) ok = false;
    byte want = (i == CODE_LEN - 1) ? (byte)(secret[i] % 7 + 1) : secret[i];
    if (c[i] != want) duress = false;
  }
  if (ok) goOpen();
  else if (duress) {
    // tashqaridan oddiy ochilishdek ko'rinadi, faqat telefonga yashirin xabar ketadi
    goOpen();
    bt.println(F("!!! XAVF KODI: seyf MAJBURLAB ochildi !!!"));
    logAdd(EV_DURESS);
  }
  else wrongAttempt();
}

void enterDigit() {
  if (state == OPEN) return;
  entered[pos++] = (byte)digitNow;
  bt.print(F("Kiritildi: ")); bt.print(pos); bt.println(F(" / 3"));
  Serial.print(F("Kiritildi: ")); Serial.print(pos); Serial.println(F(" / 3"));
  beep(1200, 50);
  if (state != ALARM) greens(pos);
  lastInput = millis();
  if (pos >= CODE_LEN) { pos = 0; finishCode(entered); }
}

// ---------------- knopkalar ----------------

// 0 = hech narsa, 1 = qisqa bosish, 2 = uzun bosish
byte readBtn(Btn& b) {
  bool s = digitalRead(b.pin);
  if (b.pin == PIN_BTN_ARM && digitalRead(PIN_BTN_ARM2) == LOW) s = LOW;
  unsigned long now = millis();
  byte ev = 0;
  if (s != b.raw) { b.raw = s; b.changeAt = now; }
  if (now - b.changeAt > 30 && s != b.stable) {
    b.stable = s;
    if (b.stable == LOW) { b.downAt = now; b.longDone = false; }
    else if (!b.longDone) ev = 1;
  }
  if (b.stable == LOW && !b.longDone && now - b.downAt > LONG_MS) { b.longDone = true; ev = 2; }
  return ev;
}

void onOk() {
  if (state == OPEN) { goLocked(); return; }
  enterDigit();
}


void stopAlarmByButton() {
  noTone(PIN_SPK); vib(false); light(false);
  wrongCount = 0;
  armed = false;
  out(F("Sirena KO'K knopka bilan o'chirildi"));
  logAdd(EV_DISARM);
  goLocked();
}

void onArmShort() {
  if (state == ALARM) { stopAlarmByButton(); return; }
  if (state == OPEN) { setArmed(!armed); return; }
  if (state == LOCKED) {
    ledsOn = !ledsOn;
    if (!ledsOn) line5(0);
    out(ledsOn ? F("Chiroqlar animatsiyasi YONDI") : F("Chiroqlar animatsiyasi O'CHDI"));
    beep(ledsOn ? 1800 : 900, 70);
  }
}

void onArmLong() {
  if (state == ALARM) { stopAlarmByButton(); return; }
  if (state == LOCKED) { setArmed(!armed); return; }
  if (state == OPEN) {
    state = SETCODE; stateTime = millis(); pos = 0; greens(0);
    out(F("YANGI KOD: buragich + sariq knopka bilan 3 ta raqam"));
    beep(1500, 60); beep(1500, 60);
  }
}

// ---------------- telefon buyruqlari ----------------
void printHelp() {
  out(F("=== QO'RIQCHI SEYF: buyruqlar ==="));
  out(F("351      - ochish (o'z kodingiz, raqamlar 1..7)"));
  out(F("YOP      - yopish"));
  out(F("ARM      - qo'riqlashni yoqish"));
  out(F("OFF 351  - qo'riqlashni o'chirish"));
  out(F("HOLAT    - hozirgi holat"));
  out(F("LOG      - oxirgi 8 voqea"));
  out(F("CHIROQ   - ichki chiroq"));
  out(F("ESHIK    - eshik sezgichi holati"));
  out(F("VOLT     - batareya kuchlanishi, 5V gacha (A5)"));
  out(F("VOLT2    - 10V gacha (2 ta ko'k rezistorli bo'luvchi bilan)"));
  out(F("STAT     - hisoblagichlar"));
  out(F("AVTO     - avto qo'riqlash yoq/o'chir"));
  out(F("TOPISH   - seyf ovoz beradi"));
  out(F("SIRENA   - vahima signali"));
  out(F("KOD 351 624 - kodni almashtirish"));
  out(F("YORDAM   - shu ro'yxat"));
}
bool helpShown = false;

bool parseCode(const char* s, byte* code) {
  byte n = 0;
  while (*s == ' ') s++;
  while (*s >= '1' && *s <= '7') {
    if (n >= CODE_LEN) return false;
    code[n++] = (byte)(*s - '0');
    s++;
  }
  return n == CODE_LEN;
}

void processLine(char* line) {
  if (!helpShown) { helpShown = true; printHelp(); }
  for (char* p = line; *p; p++) if (*p >= 'a' && *p <= 'z') *p = *p - 'a' + 'A';
  byte code[CODE_LEN];
  if (strcmp(line, "HOLAT") == 0) printStatus();
  else if (strcmp(line, "ARM") == 0) { if (state != ALARM) setArmed(true); }
  else if (strcmp(line, "YOP") == 0) { if (state == OPEN) goLocked(); else printStatus(); }
  else if (strcmp(line, "LOG") == 0) printLog();
  else if (strcmp(line, "VOLT") == 0) voltCmd(1);
  else if (strcmp(line, "VOLT2") == 0) voltCmd(2);
  else if (strcmp(line, "STAT") == 0) statCmd();
  else if (strcmp(line, "AVTO") == 0) {
    autoArm = !autoArm; EEPROM.update(EE_AUTO, autoArm ? 1 : 0); quietSince = millis();
    out(autoArm ? F("AVTO qo'riqlash YOQILDI (eshik yopiq, 60 s tinch tursa)") : F("AVTO qo'riqlash O'CHIRILDI"));
  }
  else if (strcmp(line, "ESHIK") == 0) {
    if (!doorPresent) out(F("Eshik sezgichi ulanmagan: A1 ni knopka/o'chirgich orqali GND ga ulang"));
    else out(doorClosed ? F("Eshik: YOPIQ") : F("Eshik: OCHIQ"));
  }
  else if (strcmp(line, "CHIROQ") == 0) {
    if (state == ALARM) return;
    bool on = !digitalRead(PIN_LIGHT); light(on);
    out(on ? F("Ichki chiroq YONDI") : F("Ichki chiroq O'CHDI"));
  }
  else if (strcmp(line, "SIRENA") == 0) goAlarm(WHY_PHONE);
  else if (strcmp(line, "TOPISH") == 0) {
    out(F("Men shu yerdaman!"));
    for (byte i = 0; i < 4; i++) { line5(0x1F); beep(2600, 120); line5(0); delay(120); }
  }
  else if (strcmp(line, "OFF") == 0) out(F("Qo'riqlashni o'chirish: OFF 351 (o'z kodingiz bilan)"));
  else if (strncmp(line, "OFF ", 4) == 0) {
    if (!parseCode(line + 4, code)) { out(F("Format: OFF 351")); return; }
    bool ok = true;
    for (byte i = 0; i < CODE_LEN; i++) if (code[i] != secret[i]) ok = false;
    if (!ok) { wrongAttempt(); return; }
    if (state == ALARM) { goOpen(); }
    setArmed(false);
  }
  else if (strcmp(line, "YORDAM") == 0) printHelp();
  else if (strncmp(line, "KOD ", 4) == 0) {
    byte oldC[CODE_LEN], newC[CODE_LEN];
    const char* p = line + 4;
    if (!parseCode(p, oldC)) { out(F("Format: KOD 351 624 (raqamlar 1..7)")); return; }
    while (*p == ' ') p++;
    while (*p >= '0' && *p <= '9') p++;
    if (!parseCode(p, newC)) { out(F("Format: KOD 351 624 (raqamlar 1..7)")); return; }
    bool ok = true;
    for (byte i = 0; i < CODE_LEN; i++) if (oldC[i] != secret[i]) ok = false;
    if (ok) { for (byte i = 0; i < CODE_LEN; i++) secret[i] = newC[i]; saveCode(); out(F("Yangi kod saqlandi")); logAdd(EV_NEWCODE); melodySaved(); }
    else wrongAttempt();
  }
  else if (parseCode(line, code)) {
    if (state == OPEN) { out(F("Seyf allaqachon ochiq")); return; }
    out(F("Telefondan kod qabul qilindi"));
    if (state == SETCODE) state = OPEN;
    finishCode(code);
  }
  else if (line[0]) out(F("Noma'lum buyruq. YORDAM deb yozing"));
}

// Buyruq Enter (\n yoki \r) bilan tugaydi. Telefon ilovasida "qator oxiri" o'chiq bo'lsa ham
// ishlashi uchun: 0,4 s davomida yangi belgi kelmasa, yig'ilgan matn buyruq deb olinadi.
unsigned long lastBt = 0, lastUsb = 0;
void readStream(Stream& s, char* buf, byte& len, unsigned long& lastAt) {
  while (s.available()) {
    char c = (char)s.read();
    lastAt = millis();
    if (c == '\n' || c == '\r') { if (len) { buf[len] = 0; processLine(buf); len = 0; } }
    else if (len < 23) buf[len++] = c;
  }
  if (len && millis() - lastAt > 400UL) { buf[len] = 0; processLine(buf); len = 0; }
}

// ---------------- sirena (bloklamaydigan) ----------------
void alarmTick(unsigned long now) {
  unsigned long t = now - stateTime;
  unsigned int f = 1400 + (unsigned int)((t % 800UL) * 2);      // 1400..3000 Hz ko'tariluvchi sirena
  tone(PIN_SPK, f);
  bool on = (t / 300UL) % 2;
  line5(on ? 0x15 : 0x0A);
  digitalWrite(RED[2], on ? HIGH : LOW);
  light(on);
  vib((t / 400UL) % 2);
  unsigned long limit = (alarmWhy == WHY_WRONG) ? LOCKOUT_MS : ALARM_MAXMS;
  if (t > limit) stopAlarmTimeout();
}

// ---------------- chiroqlar animatsiyasi ----------------
// Oddiy holat: "skaner" - bitta chiroq sekin (0,35 s qadam) u yoqdan bu yoqqa yuradi.
// QO'RIQLASH yoqiq: hammasi har 2 soniyada bir marta qisqa yonadi.
// OCHIQ: hammasi 3 s yonadi, 3 s o'chadi.
// Kod terilayotganda (4 s): D12, D7, D5 = nechta raqam, D8, D13 = xatolar.
void ledTick(unsigned long now) {
  if (state == ALARM) return;                      // sirena o'zi boshqaradi
  if (state == OPEN) { line5(((now - stateTime) / 3000UL) % 2 == 0 ? 0x1F : 0); digitalWrite(13, LOW); return; }
  if (state == SETCODE) { greens(pos); reds(0); return; }
  if (pos > 0 || now - lastInput < 4000UL) { greens(pos); reds(wrongCount > 3 ? 3 : wrongCount); return; }
  digitalWrite(13, LOW);
  if (!ledsOn) { line5(0); return; }
  if (armed) {
    line5((now % 2000UL) < 300UL ? 0x1F : 0);
  } else {
    byte st = (byte)((now / 350UL) % 8);
    byte idx = st < 5 ? st : (byte)(8 - st);
    line5((byte)(1 << idx));
  }
}

void doorTick() {
  bool raw = digitalRead(PIN_DOOR) == LOW;          // LOW = kontakt ulangan = yopiq
  unsigned long now = millis();
  if (raw != doorRaw) { doorRaw = raw; doorChangeAt = now; }
  if (now - doorChangeAt < 300UL || raw == doorClosed) {
    // ochiq seyf eshigi yopilib 2 s tursa - o'zi qulflanadi
    if (doorPresent && doorClosed && state == OPEN && doorClosedAt && now - doorClosedAt > 2000UL) {
      doorClosedAt = 0; out(F("Eshik yopildi - seyf qulflanadi")); goLocked();
    }
    return;
  }
  doorClosed = raw;
  if (!doorPresent) {
    if (doorClosed) { doorPresent = true; out(F("Eshik sezgichi topildi: eshik YOPIQ")); }
    return;
  }
  if (doorClosed) {
    out(F("Eshik YOPILDI"));
    doorClosedAt = (state == OPEN) ? now : 0;
    return;
  }
  doorClosedAt = 0;
  if (state == OPEN || state == SETCODE) { out(F("Eshik ochildi")); return; }
  if (state == ALARM) return;
  // seyf qulflangan, lekin eshik ochildi
  if (armed) { goAlarm(WHY_DOOR); return; }
  out(F("DIQQAT: eshik KODSIZ ochildi!"));
  logAdd(EV_DOOR_FORCED);
  for (byte i = 0; i < 3; i++) { reds(3); beep(2400, 120); reds(0); delay(80); }
  reds(wrongCount > 3 ? 3 : wrongCount);
}

// ---------------- asosiy ----------------
void setup() {
  pinMode(PIN_BT_STATE, INPUT_PULLUP);   // sim ulanmagan bo'lsa doim HIGH -> faqat 1 marta chiqadi
  pinMode(PIN_BTN_OK, INPUT_PULLUP);
  pinMode(PIN_BTN_ARM, INPUT_PULLUP);
  pinMode(PIN_BTN_ARM2, INPUT_PULLUP);
  pinMode(PIN_SPK, OUTPUT);
  pinMode(PIN_LIGHT, OUTPUT);
  pinMode(PIN_VIB, OUTPUT);
  pinMode(PIN_DOOR, INPUT_PULLUP);
  for (byte i = 0; i < 3; i++) { pinMode(GREEN[i], OUTPUT); pinMode(RED[i], OUTPUT); }
  Serial.begin(9600);
  bt.begin(9600);
  eeInit();
  loadCode();
  autoArm = EEPROM.read(EE_AUTO) != 0;
  pinMode(PIN_VOLT, INPUT);
  digitNow = potDigit();
  light(true);
  melodyStart();
  buzz(300);                     // vibromotor sinovi: yoqilganda 0,3 s titraydi
  light(false);
  out(F("QO'RIQCHI SEYF v9 tayyor. Kod: buragich + sariq knopka."));
  out(F("Buyruqlar ro'yxati: YORDAM"));
  stateTime = millis();
}

void loop() {
  unsigned long now = millis();

  // buragich
  int d = potDigit();
  if (d != digitNow) {
    digitNow = d;
    if (state != OPEN) { digitSound(digitNow); outDigit(digitNow); lastInput = millis(); }
  }

  // knopkalar
  byte e = readBtn(bOk);
  if (e) lastInput = millis();
  if (e == 1) onOk();
  byte a = readBtn(bArm);
  if (a == 1) onArmShort();
  else if (a == 2) onArmLong();

  // telefon ulandi -> buyruqlar ro'yxati (HC-05 STATE oyog'i D2 ga ulangan bo'lsa)
  {
    static bool btWas = false; static unsigned long btHighAt = 0;
    bool btNow = digitalRead(PIN_BT_STATE) == HIGH;
    if (btNow && !btWas) btHighAt = millis();
    if (btNow && btHighAt && millis() - btHighAt > 1500UL) {
      btHighAt = 0; helpShown = true;
      out(F("Salom! Seyf ulandi."));
      printHelp(); printStatus();
    }
    if (!btNow) btHighAt = 0;
    btWas = btNow;
  }
  // telefon
  readStream(bt, lineBt, lenBt, lastBt);
  readStream(Serial, lineUsb, lenUsb, lastUsb);

  // eshik sezgichi
  doorTick();

  // AVTO qo'riqlash: yopiq, qo'riqlanmagan, eshik yopiq, 60 s hech kim tegmasa
  if (autoArm && doorPresent && doorClosed && state == LOCKED && !armed && pos == 0) {
    if (quietSince == 0 || millis() - lastInput < 1000UL) quietSince = millis();
    else if (millis() - quietSince > 60000UL) {
      quietSince = 0;
      out(F("60 s tinch: qo'riqlash o'zi yoqiladi"));
      logAdd(EV_AUTOARM);
      setArmed(true);
    }
  } else quietSince = 0;

  // holat taymerlari
  now = millis();
  if (state == ALARM) alarmTick(now);
  else if ((state == OPEN || state == SETCODE) && now - stateTime > OPEN_MS) { out(F("Vaqt tugadi")); goLocked(); }
  ledTick(millis());
}
