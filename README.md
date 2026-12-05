# ArduMobil

Telefonning o'zida Arduino kodini yozish, **kompilyatsiya qilish** (internetsiz) va **OTG orqali plataga yuklash** uchun Android ilova.

## Imkoniyatlar
- Kod muharriri: rangli sintaksis, qator raqamlari, avto-chekinish, `{ } ( ) ;` tugmalari, Undo/Redo, bir nechta fayl (tab).
- Kompilyator telefon ichida: **avr-gcc 7.3.0 + avr-libc 2.0**, Arduino yadrosi **ArduinoCore-avr 1.8.6** (Arduino IDE 1.8.19 bilan bir xil versiya).
- Xatolar o'zbekcha maslahat bilan, bosilsa xato qatoriga o'tadi.
- Prototiplar Arduino IDE dan aqlliroq: `struct` dan keyin qo'yiladi (IDE 1.8 dagi "'X' was not declared" xatosi bo'lmaydi).
- Yuklash: STK500 (optiboot va **eski Nano bootloader**, 57600 baud).
- USB drayverlar ilova ichida: **CH340/CH341**, FTDI, CP210x, PL2303, CDC (asl Uno).
- Serial monitor (baud tanlash, qator oxiri, avto aylantirish).
- Kutubxonalar: EEPROM, SPI, SoftwareSerial, Wire, Servo, LiquidCrystal, Stepper + GitHub ZIP orqali qo'shish.
- Misollar (o'zbekcha izohli), shu jumladan "Qo'riqchi seyf" loyihasi.
- Plata: Nano (Old Bootloader), Nano, Uno.

## Talablar
- Android 8.0+ (minSdk 26), **arm64-v8a** protsessor.
- OTG adapter + Nano uchun USB sim.

## Build
GitHub Actions: `.github/workflows/android-build.yml`. Loyiha ZIP i repoga yuklanadi, workflow uni ochadi, APK ni `ArduMobil-apk` artifact sifatida beradi.

## Kompilyator qanday qurilgan
`toolchain/build-avr-toolchain.sh` - Ubuntu 24.04 dagi `gcc-avr` / `binutils-avr` manba paketlaridan `zig cc` (musl, statik) bilan aarch64 uchun yig'adi.
Natija `app/src/main/jniLibs/arm64-v8a/lib*.so` (Android faqat shu papkadagi fayllarni ishga tushirishga ruxsat beradi) va `assets/toolchain/sysroot.zip`.
