// AnalogOqish: A0 dagi kuchlanishni (potensiometr) o'qib, Serial monitorga chiqaradi
void setup() {
  Serial.begin(9600);
}

void loop() {
  int qiymat = analogRead(A0);              // 0..1023
  float volt = qiymat * (5.0 / 1023.0);
  Serial.print("A0 = ");
  Serial.print(qiymat);
  Serial.print("  (");
  Serial.print(volt, 2);
  Serial.println(" V)");
  delay(300);
}
