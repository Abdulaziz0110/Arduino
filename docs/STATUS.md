# ArduMobil — holat (STATUS)

Sana: 2026-12-04 · Versiya: 1.0 (birinchi topshirish)

## VERIFIED — shu yerda haqiqatan sinab ko'rilgan

| Nima | Qanday sinaldi |
|---|---|
| Telefon uchun kompilyator (avr-gcc 7.3.0, binutils 2.26, aarch64, statik musl) | Ubuntu 24.04 `gcc-avr` / `binutils-avr` manbalaridan `toolchain/build-avr-toolchain.sh` bilan yig'ildi. Hamma fayl `ELF aarch64, statically linked, stripped`, segmentlar 16 KB ga tekislangan (Android 15+). |
| Kompilyator Android'dagi kabi joylashuvda ishlaydi | `lib*.so` fayllar alohida papkada, toolchain esa symlinklar bilan (xuddi `nativeLibraryDir` dagidek). qemu-aarch64 orqali 11 ta misolning hammasi kompilyatsiya bo'ldi. |
| Natija Arduino IDE bilan bir xil | aarch64 kompilyator chiqargan HEX, Ubuntu'dagi rasmiy avr-gcc chiqargan HEX bilan **bayt-ma-bayt bir xil** (Blink, Servo, Bluetooth, Qo'riqchi seyf va boshqalar). |
| Jarayonlar zanjiri (gcc → cc1 → as, collect2 → ld) symlink orqali | Shu skriptning x86_64 nusxasi bilan, `PATH` bo'sh holda, qemu'siz ishga tushirildi: 11/11 misol, HEX aarch64 niki bilan bir xil. |
| Ishlatiladigan tizim chaqiruvlari | strace: faqat oddiy POSIX chaqiruvlar (openat, mmap, vfork/clone, wait4, prlimit64, sched_getaffinity, mremap...). clone3/rseq/statx yo'q — Android seccomp ruxsat beradiganlari. |
| Firmware haqiqatan ishlaydi | Blink HEX simavr (ATmega328P, 16 MHz) da ishga tushirildi: har soniyada `millis()` chiqardi. |
| Sketch preprotsessori | 7 ta unit test: prototiplar, `struct`/`enum`/`typedef` dan keyin joylashtirish, ISR, standart argumentlar, izoh/satrlar, ko'p qatorli imzo, bir nechta .ino, `#line` xaritasi. |
| Xatolarni ko'rsatish | gcc xatosi asl `.ino` fayl va qatoriga to'g'ri bog'lanadi (`Xato.ino:4`), o'zbekcha maslahat bilan. |
| STK500 yuklagich | Soxta bootloader emulyatorida: yozish + tekshirish, javob yo'q holatidagi aniq xabar, noto'g'ri imzo. |
| Intel HEX o'qish, avr-size tahlili | Unit testlar. |
| O'rnatish oqimi (assets → toolchain) | Ilovadagi `ZipUtil` va `ToolchainLayout` bilan aynan shu fayllardan o'rnatib, kompilyatsiya qilindi (E2E). Zip-slip himoyasi testlangan. |
| Kutubxonalar | EEPROM, SPI, SoftwareSerial, Wire, Servo, LiquidCrystal, Stepper — bog'liqliklari bilan avtomatik topiladi va kompilyatsiya bo'ladi. |
| Statik tekshiruv (`tools/verify.py`) | Ichki importlar, barcha R.string kalitlari va argument soni/turi, `%`/apostrof qoidalari, @OptIn, `!!`/runBlocking/removeFirst yo'qligi, BOM/NBSP yo'qligi — toza. |
| Engine testlari | 16/16 o'tdi (kotlinc bilan). |

## IMPLEMENTED-UNVERIFIED — yozilgan, lekin bu yerda sinab bo'lmadi

| Nima | Sabab / qanday tekshiriladi |
|---|---|
| Android ilovaning Gradle build'i (Compose UI) | Bu muhitda Google Maven yopiq — app moduli GitHub Actions'da birinchi marta kompilyatsiya bo'ladi. Xato chiqsa, log'ni yuboring. |
| Kompilyatorni haqiqiy telefonda ishga tushirish | nativeLibraryDir dan exec (targetSdk 35 da ruxsat etilgan yo'l). Ilova o'zi birinchi ishga tushishda `avr-gcc --version` bilan sinaydi va xatoni ekranda ko'rsatadi. |
| OTG orqali Nano ga yuklash (CH340, eski bootloader, 57600) | Haqiqiy plata kerak. Protokol emulyatorda sinalgan. |
| Serial monitor | Haqiqiy plata kerak. |
| Telefonda kompilyatsiya tezligi | Taxminan: birinchi marta (yadro bilan) 20–60 s, keyin 5–15 s. |

## NOT-IMPLEMENTED — keyingi bosqichlar

- ESP32 / ESP8266 (boshqa kompilyator — xtensa), Mega 2560 (STK500v2), Leonardo/Micro (USB bootloader).
- Kod avto-to'ldirish, qidirish/almashtirish.
- Internetdan kutubxona menejeri (hozir: GitHub ZIP ni qo'lda qo'shish).
- LTO yo'q: kod Arduino IDE dagidan biroz kattaroq chiqadi (Qo'riqchi seyf: 14 086 bayt / 30 720).
- armv7 (32-bit) va x86 telefonlar.

## Yangilanish
- IMPLEMENTED-UNVERIFIED: Ilova ichida yangilanish (GitHub Releases, ochilganda tekshiradi, yuklab olib o'rnatadi)
- VERIFIED: AppVersion testlari (tag -> build raqami)
