#!/usr/bin/env bash
# Ubuntu'dagi gcc-avr dan ilovadagidek papka tuzilmasini (symlinklar bilan) yasaydi. Faqat testlar uchun.
# Ishlatish: tools/mk-system-toolchain.sh <chiqish_papka>
set -euo pipefail
R=$(realpath -m "$1"); V=$(avr-gcc -dumpversion)
rm -rf "$R"; mkdir -p "$R/bin" "$R/libexec/gcc/avr/$V" "$R/avr/bin" "$R/lib/gcc/avr/$V" "$R/avr/lib"
for t in gcc g++ ar objcopy size; do ln -s "$(command -v avr-$t)" "$R/bin/avr-$t"; done
for t in cc1 cc1plus collect2; do ln -s "/usr/lib/gcc/avr/$V/$t" "$R/libexec/gcc/avr/$V/$t"; done
ln -s /usr/lib/avr/bin/as "$R/avr/bin/as"; ln -s /usr/lib/avr/bin/ld "$R/avr/bin/ld"
cp -r /usr/lib/gcc/avr/$V/{include,include-fixed,device-specs,avr5,avr6,libgcc.a} "$R/lib/gcc/avr/$V/"
cp -r /usr/lib/avr/include "$R/avr/"
cp -r /usr/lib/avr/lib/{avr5,avr6,ldscripts} "$R/avr/lib/"
echo "$V" > "$R/GCC_VERSION"
echo "OK: $R"
