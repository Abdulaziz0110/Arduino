// Servo: servoning sariq simini 9-pinga, qizilini 5V ga, qora/jigarrangini GND ga ulang
#include <Servo.h>

Servo servo;

void setup() {
  servo.attach(9);
}

void loop() {
  for (int burchak = 0; burchak <= 180; burchak++) { servo.write(burchak); delay(15); }
  for (int burchak = 180; burchak >= 0; burchak--) { servo.write(burchak); delay(15); }
}
