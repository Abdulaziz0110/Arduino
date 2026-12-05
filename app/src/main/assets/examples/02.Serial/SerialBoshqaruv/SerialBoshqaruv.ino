// SerialBoshqaruv: Serial monitordan "1" yuborsangiz LED yonadi, "0" - o'chadi
void setup() {
  Serial.begin(9600);
  pinMode(LED_BUILTIN, OUTPUT);
  Serial.println("Buyruq: 1 - yoqish, 0 - o'chirish");
}

void loop() {
  if (Serial.available()) {
    char c = Serial.read();
    if (c == '1') { digitalWrite(LED_BUILTIN, HIGH); Serial.println("LED yoniq"); }
    if (c == '0') { digitalWrite(LED_BUILTIN, LOW);  Serial.println("LED o'chiq"); }
  }
}
