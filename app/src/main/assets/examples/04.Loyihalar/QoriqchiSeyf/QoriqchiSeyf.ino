/*
  QO'RIQCHI SEYF  -  nur bilan himoyalangan aqlli seyf
  =====================================================
  Ulanishlar (aniq sxema bilan bir xil):
    A7      - BURAGICH (potensiometr) o'rta oyog'i: raqam 0..9 tanlanadi.
              Chetki oyoqlari: 5V va GND (I50 = 5V, I51 = A7, I52 -> sim -> GND)
    A0      - SARIQ knopka (raqamni tasdiqlash), ikkinchi oyog'i GND
    A2      - KO'K knopka (qo'riqlashni yoqish/o'chirish), ikkinchi oyog'i GND
              (A2 ishlamasa: simni D4 ga ulang - ikkalasi ham ishlaydi)
    D5,D6,D7  - 3 ta yashil LED (kod qancha terilgani)
    D8,D12,D13- 3 ta qizil LED (xato urinishlar)
    D9      - dinamik (T1 tranzistor orqali)
    A4      - ichki oq chiroqlar (T2 tranzistor orqali)
    A3      - vibromotor (T3 tranzistor orqali)
    A5      - ko'k LED (nur manbai)
    A1      - quyosh paneli (+ simi) - nur sezgichi
    D10     - HC-05 TXD (telefon -> seyf buyruqlari)

  Qanday ishlatiladi:
    * Buragichni o'ngga buring: 1..7 uch marta takrorlanadi. Har raqam o'z notasi bilan:
      1=do 2=re 3=mi 4=fa 5=sol 6=lya 7=si. Eng chapga burab qo'ysangiz 1.
    * SARIQ knopka - shu raqamni kiritadi. 3 ta raqam = kod. Boshlang'ich kod: 3-5-1 (raqamlar 1..7)
      (mi -> sariq, sol -> sariq, do -> sariq)
    * To'g'ri kod  -> seyf OCHILADI: kuy, ichki chiroq, yashil "to'lqin".
      Ochiq paytda SARIQ knopka -> seyf yopiladi. 20 soniyadan keyin o'zi yopiladi.
    * Noto'g'ri kod -> qizil LED yonadi, titraydi. 3 marta xato -> SIRENA (30 s).
    * KO'K knopka:
      - sirena chalayotganda (qisqa yoki uzun) -> SIRENA O'CHADI va qo'riqlash o'chadi;
      - seyf yopiq, qisqa bosish -> chiroqlar animatsiyasi O'CHADI / qayta YONADI;
      - seyf yopiq, 2 soniya bosib turish -> QO'RIQLASH yoqiladi / o'chadi;
      - seyf ochiq, qisqa bosish -> qo'riqlash yoqiladi / o'chadi;
      - seyf ochiq, 2 soniya bosib turish -> YANGI KOD kiritish.

  Telefondan (Serial Bluetooth Terminal, HC-05 ga ulanib):
    351          - kodni yuborish (seyfni ochish, sirenani to'xtatish)
    ARM          - qo'riqlashni yoqish
    YOP          - seyfni yopish
    HOLAT        - holat va nur kuchi
    KOD 351 624  - kodni o'zgartirish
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
const byte PIN_BEAM = A5;      // ko'k LED
const byte PIN_SENSOR = A1;    // quyosh paneli
const byte GREEN[3] = {12, 7, 5};   // kod terilganda ketma-ket yonadi: 1-raqam D12, 2-raqam D7, 3-raqam D5
const byte RED[3]   = {8, 13, 6};   // xato urinishlar soni

SoftwareSerial bt(10, 11);

// ---------------- sozlamalar ----------------
// Buragichda raqamlar orasidagi "ushlab turish" chegarasi (titrashga qarshi)
// Quyosh paneli olib tashlangan: nur qo'riqchisi o'chiq. Panelni qayta ulasangiz true qiling.
const bool BEAM_ENABLED = false;
const int POT_HYST = 14;
const int POT_ZONES = 21;   // 3 aylanish x 7 raqam
const byte DIGITS = 7;      // raqamlar 1..7 (do..si)
const byte CODE_LEN = 3;
const byte EE_MAGIC = 0x5A;
const unsigned long OPEN_MS     = 20000UL;
const unsigned long LOCKOUT_MS  = 30000UL;
const unsigned long ALARM_MAXMS = 60000UL;
const unsigned long LONG_MS     = 2000UL;
const unsigned long BEAM_PERIOD = 30UL;   // nurni o'lchash oralig'i, ms
const byte BEAM_CUT_COUNT = 3;            // ketma-ket nechta o'lchov "kesildi" bo'lsa

enum State { LOCKED, OPEN, ALARM, SETCODE };
enum AlarmWhy { WHY_NONE, WHY_BEAM, WHY_WRONG, WHY_PHONE };

byte secret[CODE_LEN] = {3, 5, 1};
byte entered[CODE_LEN];
byte pos = 0;
byte wrongCount = 0;
State state = LOCKED;
AlarmWhy alarmWhy = WHY_NONE;
bool armed = false;
unsigned long stateTime = 0;

int digitNow = 0;

int beamOn = 0, beamOff = 0, beamDiff = 0;
int beamBase = 0;
int beamOnBase = 0;   // panelga tushayotgan umumiy yorug'lik (soya sezish uchun)
byte beamCutRun = 0;
unsigned long beamLast = 0;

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
enum Ev { EV_OPEN, EV_CLOSE, EV_WRONG, EV_ALARM_BEAM, EV_ALARM_WRONG, EV_ALARM_PHONE, EV_ARM, EV_DISARM, EV_NEWCODE };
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
      case EV_ALARM_BEAM:  out(F("SIRENA: nur kesildi")); break;
      case EV_ALARM_WRONG: out(F("SIRENA: 3 marta xato")); break;
      case EV_ALARM_PHONE: out(F("SIRENA: telefondan")); break;
      case EV_ARM:         out(F("qo'riqlash yoqildi")); break;
      case EV_DISARM:      out(F("qo'riqlash o'chirildi")); break;
      case EV_NEWCODE:     out(F("yangi kod saqlandi")); break;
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

// ---------------- nur ----------------
void beamMeasure() {
  digitalWrite(PIN_BEAM, LOW);
  delay(4);
  beamOff = analogRead(PIN_SENSOR);
  digitalWrite(PIN_BEAM, HIGH);
  delay(4);
  beamOn = analogRead(PIN_SENSOR);
  beamDiff = beamOn - beamOff;
}
void beamCalibrate() {
  long sum = 0, sumOn = 0;
  for (byte i = 0; i < 16; i++) { beamMeasure(); sum += beamDiff; sumOn += beamOn; delay(10); }
  beamBase = (int)(sum / 16);
  beamOnBase = (int)(sumOn / 16);
  outNum(F("Panel yorug'ligi: "), beamOnBase);
  beamCutRun = 0;
  outNum(F("Nur kuchi: "), beamBase);
  if (beamOnBase < 40) out(F("DIQQAT: panel yorug'lik sezmayapti! Ulanishini tekshiring"));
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
  beamMeasure();
  outNum(F("Panel (ko'k yoniq): "), beamOn);
  outNum(F("Panel (ko'k o'chiq): "), beamOff);
  outNum(F("Nur hozir: "), beamDiff);
  outNum(F("Nur asosiy: "), beamBase);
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
  melodyOpen();
  greens(3);
}

void goAlarm(AlarmWhy why) {
  if (state == ALARM) return;
  state = ALARM; alarmWhy = why; stateTime = millis(); pos = 0;
  greens(0);
  vib(true);
  if (why == WHY_BEAM) { out(F("DIQQAT! NUR KESILDI - SIRENA!")); logAdd(EV_ALARM_BEAM); }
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
    if (BEAM_ENABLED) beamCalibrate();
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
  bool ok = true;
  for (byte i = 0; i < CODE_LEN; i++) if (c[i] != secret[i]) ok = false;
  if (ok) goOpen(); else wrongAttempt();
}

void enterDigit() {
  if (state == OPEN) return;
  entered[pos++] = (byte)digitNow;
  outNum(F("Raqam kiritildi. Jami: "), pos);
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

bool ledsOn = true;   // oddiy holatdagi chiroqlar animatsiyasi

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
  out(F("PANEL    - quyosh paneli sinovi (10 s)"));
  out(F("LOG      - oxirgi 8 voqea"));
  out(F("CHIROQ   - ichki chiroq"));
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
  else if (strcmp(line, "PANEL") == 0) {
    out(F("Panel 10 soniya o'lchanadi. Qo'l bilan to'sib ko'ring:"));
    for (byte i = 0; i < 30; i++) { beamMeasure(); outNum(F("Panel: "), beamOn); delay(300); }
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

// ---------------- asosiy ----------------
void setup() {
  pinMode(PIN_BT_STATE, INPUT_PULLUP);   // sim ulanmagan bo'lsa doim HIGH -> faqat 1 marta chiqadi
  pinMode(PIN_BTN_OK, INPUT_PULLUP);
  pinMode(PIN_BTN_ARM, INPUT_PULLUP);
  pinMode(PIN_BTN_ARM2, INPUT_PULLUP);
  pinMode(PIN_SPK, OUTPUT);
  pinMode(PIN_LIGHT, OUTPUT);
  pinMode(PIN_VIB, OUTPUT);
  pinMode(PIN_BEAM, OUTPUT);
  for (byte i = 0; i < 3; i++) { pinMode(GREEN[i], OUTPUT); pinMode(RED[i], OUTPUT); }
  Serial.begin(9600);
  bt.begin(9600);
  loadCode();
  digitNow = potDigit();
  digitalWrite(PIN_BEAM, HIGH);
  light(true);
  melodyStart();
  buzz(300);                     // vibromotor sinovi: yoqilganda 0,3 s titraydi
  light(false);
  out(F("QO'RIQCHI SEYF tayyor. Kod: buragich + sariq knopka."));
  stateTime = millis();
}

void loop() {
  unsigned long now = millis();

  // buragich
  int d = potDigit();
  if (d != digitNow) {
    digitNow = d;
    if (state != OPEN) { digitSound(digitNow); outNum(F("Raqam: "), digitNow); lastInput = millis(); }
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

  // nur  (vaqtni yangidan olamiz: yuqoridagi amallar holatni o'zgartirgan bo'lishi mumkin)
  now = millis();
  if (now - beamLast >= BEAM_PERIOD) {
    beamLast = now;
    if (BEAM_ENABLED && armed && state != OPEN && state != ALARM) {
      beamMeasure();
      bool cut = false;
      if (beamBase >= 30 && beamDiff < beamBase / 2) cut = true;                 // kuchli nur manbai kesildi
      if (beamOnBase >= 40 && beamOn < beamOnBase - beamOnBase * 3 / 10) cut = true;  // panelga soya tushdi (-30%)
      if (cut) {
        if (++beamCutRun >= BEAM_CUT_COUNT) goAlarm(WHY_BEAM);
      } else {
        beamCutRun = 0;
        // xona yorug'ligi sekin o'zgarsa (bulut, chiroq) - asosni sekin moslaymiz (~1 s da 1/32)
        static byte adapt = 0;
        if (++adapt >= 33) { adapt = 0; beamOnBase += (beamOn - beamOnBase) / 32; }
      }
    } else digitalWrite(PIN_BEAM, HIGH);
  }

  // holat taymerlari
  now = millis();
  if (state == ALARM) alarmTick(now);
  else if ((state == OPEN || state == SETCODE) && now - stateTime > OPEN_MS) { out(F("Vaqt tugadi")); goLocked(); }
  ledTick(millis());
}
