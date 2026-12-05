// Tugma: 2-pin va GND orasiga knopka ulang. Bosilganda LED yonadi.
const int TUGMA = 2;

void setup() {
  pinMode(TUGMA, INPUT_PULLUP);     // ichki rezistor: bosilmasa HIGH
  pinMode(LED_BUILTIN, OUTPUT);
}

void loop() {
  bool bosildi = digitalRead(TUGMA) == LOW;
  digitalWrite(LED_BUILTIN, bosildi ? HIGH : LOW);
}
