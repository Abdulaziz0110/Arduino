// SerialSalom: har soniyada xabar yuboradi. Serial monitorni 9600 baud da oching.
unsigned long hisob = 0;

void setup() {
  Serial.begin(9600);
  Serial.println("Salom! Arduino ishga tushdi.");
}

void loop() {
  hisob++;
  Serial.print("Soniya: ");
  Serial.println(hisob);
  delay(1000);
}
