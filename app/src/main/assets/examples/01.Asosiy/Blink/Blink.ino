// Blink: platadagi LED (13-pin) yarim soniyada yonib-o'chadi
void setup() {
  pinMode(LED_BUILTIN, OUTPUT);
}

void loop() {
  digitalWrite(LED_BUILTIN, HIGH);  // yoqish
  delay(500);
  digitalWrite(LED_BUILTIN, LOW);   // o'chirish
  delay(500);
}
