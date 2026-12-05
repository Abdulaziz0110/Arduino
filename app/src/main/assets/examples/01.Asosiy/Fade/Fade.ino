// Fade: 9-pindagi LED sekin yorishib, sekin so'nadi (PWM)
const int LED = 9;   // 220 Om rezistor orqali LED ulang
int yorqinlik = 0;
int qadam = 5;

void setup() {
  pinMode(LED, OUTPUT);
}

void loop() {
  analogWrite(LED, yorqinlik);
  yorqinlik += qadam;
  if (yorqinlik <= 0 || yorqinlik >= 255) qadam = -qadam;
  delay(30);
}
