#!/usr/bin/env bash
# Android (arm64) uchun statik avr-gcc 7.3.0 + binutils 2.26 yig'ish.
# Ishlatish: build-avr-toolchain.sh <src_dir> <work_dir> <out_dir>
#   src_dir  - apt-get source bilan olingan: gcc-avr, binutils-avr, gmp, mpfr4, mpclib3
#   out_dir  - natija: bin/, libexec/, avr/bin/ (aarch64 statik ELF) + sysroot (Ubuntu paketlaridan)
# Talab: Ubuntu 24.04, apt: gcc-avr avr-libc binutils-avr texinfo bison flex, pip: ziglang
set -euo pipefail

SRC=$(realpath "$1"); WORK=$(realpath -m "$2"); OUT=$(realpath -m "$3")
TARGET_HOST=${TARGET_HOST:-aarch64-linux-musl}
JOBS=${JOBS:-$(nproc)}
mkdir -p "$WORK" "$OUT"

ZIGDIR=$(python3 -c "import ziglang,os;print(os.path.dirname(ziglang.__file__))")
ZIG="$ZIGDIR/zig"
W="$WORK/wrap"; mkdir -p "$W"
# Bog'lashda 16 KB sahifa tekislash (Android 15+ qurilmalari uchun)
cat > "$W/$TARGET_HOST-gcc" <<EOF
#!/bin/sh
L="-Wl,-z,max-page-size=16384 -s"
for a in "\$@"; do case "\$a" in -c|-E|-S|-M|-MM) L="";; esac; done
exec "$ZIG" cc -target $TARGET_HOST -O2 -fno-sanitize=all "\$@" \$L
EOF
cat > "$W/$TARGET_HOST-g++" <<EOF
#!/bin/sh
# GCC o'z .c fayllarini C++ sifatida kompilyatsiya qiladi (g++ kabi). clang++ esa .c ni C deb oladi,
# shuning uchun kompilyatsiya rejimida -x c++ qo'shamiz (bog'lashda emas).
X=""
for a in "\$@"; do case "\$a" in -c|-E|-S) X="-x c++";; esac; done
L="-Wl,-z,max-page-size=16384 -s"; [ -n "\$X" ] && L=""
exec "$ZIG" c++ -target $TARGET_HOST -O2 -fno-sanitize=all -std=gnu++98 -Wno-register -Wno-deprecated \$X "\$@" \$L
EOF
cat > "$W/$TARGET_HOST-ar" <<EOF
#!/bin/sh
exec "$ZIG" ar "\$@"
EOF
cat > "$W/$TARGET_HOST-ranlib" <<EOF
#!/bin/sh
exec "$ZIG" ranlib "\$@"
EOF
cat > "$W/$TARGET_HOST-strip" <<EOF
#!/bin/sh
# zig da strip yo'q: llvm-objcopy orqali
exec "$ZIG" objcopy --strip-all "\$@"
EOF
chmod +x "$W"/*
export PATH="$W:$PATH"
HOSTCC="$TARGET_HOST-gcc"; HOSTCXX="$TARGET_HOST-g++"

unpack() { # $1 = tar fayl, $2 = maqsad papka
  [ -d "$2" ] && return 0
  mkdir -p "$2.tmp"; tar xf "$1" -C "$2.tmp"
  mv "$2.tmp"/* "$2"; rmdir "$2.tmp"
}

cd "$WORK"
unpack "$(ls "$SRC"/gmp_*.orig.tar.*)" gmp-src
# dfsg tarballda doc/ yo'q - bo'sh Makefile.in bilan to'ldiramiz
if [ ! -f gmp-src/doc/Makefile.in ]; then
  mkdir -p gmp-src/doc
  printf 'all:\ninstall:\ninstall-data:\ninstall-exec:\ncheck:\nclean:\ndistclean:\n\trm -f Makefile\nuninstall:\ninstall-strip:\n.PHONY: all install check clean distclean\n' > gmp-src/doc/Makefile.in
fi
unpack "$(ls "$SRC"/mpfr4_*.orig.tar.*)" mpfr-src
unpack "$(ls "$SRC"/mpclib3_*.orig.tar.*)" mpc-src
unpack "$(ls "$SRC"/binutils-avr_*.orig.tar.*)" binutils-src
unpack "$(ls "$SRC"/gcc-avr_*.orig.tar.*)" gcc-src

# Debian yamoqlari (gcc-avr)
if [ ! -f gcc-src/.patched ]; then
  mkdir -p gcc-deb; tar xf "$(ls "$SRC"/gcc-avr_*.debian.tar.*)" -C gcc-deb
  ( cd gcc-src/gcc 2>/dev/null && true )
  # Ubuntu orig: gcc-src/gcc/ ichida haqiqiy daraxt
  for p in $(grep -v '^#' gcc-deb/debian/patches/series); do
    echo "patch: $p"; patch -d gcc-src -p1 -N --forward < "gcc-deb/debian/patches/$p" || true
  done
  touch gcc-src/.patched
fi
GCCTREE=gcc-src; [ -f gcc-src/gcc/configure ] && [ -d gcc-src/gcc/gcc ] && GCCTREE=gcc-src/gcc
BINTREE=binutils-src; [ -d binutils-src/binutils/bfd ] && BINTREE=binutils-src/binutils

HOSTPREFIX="$WORK/hostlibs"
# --- gmp ---
if [ ! -f "$HOSTPREFIX/lib/libgmp.a" ]; then
  rm -rf b-gmp; mkdir b-gmp; cd b-gmp
  CC=$HOSTCC CXX=$HOSTCXX AR=$TARGET_HOST-ar RANLIB=$TARGET_HOST-ranlib \
    ../gmp-src/configure --host=$TARGET_HOST --build=x86_64-linux-gnu --prefix="$HOSTPREFIX" \
    --disable-shared --enable-static --disable-assembly
  make -j"$JOBS" && make install; cd ..
fi
# --- mpfr ---
if [ ! -f "$HOSTPREFIX/lib/libmpfr.a" ]; then
  rm -rf b-mpfr; mkdir b-mpfr; cd b-mpfr
  CC=$HOSTCC AR=$TARGET_HOST-ar RANLIB=$TARGET_HOST-ranlib \
    ../mpfr-src/configure --host=$TARGET_HOST --build=x86_64-linux-gnu --prefix="$HOSTPREFIX" \
    --disable-shared --enable-static --with-gmp="$HOSTPREFIX"
  make -j"$JOBS" && make install; cd ..
fi
# --- mpc ---
if [ ! -f "$HOSTPREFIX/lib/libmpc.a" ]; then
  rm -rf b-mpc; mkdir b-mpc; cd b-mpc
  CC=$HOSTCC AR=$TARGET_HOST-ar RANLIB=$TARGET_HOST-ranlib \
    ../mpc-src/configure --host=$TARGET_HOST --build=x86_64-linux-gnu --prefix="$HOSTPREFIX" \
    --disable-shared --enable-static --with-gmp="$HOSTPREFIX" --with-mpfr="$HOSTPREFIX"
  make -j"$JOBS" && make install; cd ..
fi

STAGE="$WORK/stage"   # DESTDIR
PREFIX=/opt/avr
# --- binutils ---
if [ ! -f "$STAGE$PREFIX/bin/avr-as" ]; then
  rm -rf b-binutils; mkdir b-binutils; cd b-binutils
  CC=$HOSTCC CXX=$HOSTCXX AR=$TARGET_HOST-ar RANLIB=$TARGET_HOST-ranlib \
  CC_FOR_BUILD=gcc CXX_FOR_BUILD=g++ CFLAGS="-O2" CXXFLAGS="-O2" LDFLAGS="-static" \
    "../$BINTREE/configure" --host=$TARGET_HOST --build=x86_64-linux-gnu --target=avr \
    --prefix=$PREFIX --disable-nls --disable-werror --disable-gdb --disable-sim \
    --disable-libdecnumber --disable-readline --disable-plugins --disable-shared --enable-static \
    --without-zlib --with-system-zlib=no
  make -j"$JOBS" MAKEINFO=true all-binutils all-gas all-ld
  make MAKEINFO=true DESTDIR="$STAGE" install-binutils install-gas install-ld
  cd ..
fi
# --- gcc (faqat kompilyator: driver, cc1, cc1plus, collect2) ---
if [ ! -f "$STAGE$PREFIX/bin/avr-gcc" ]; then
  rm -rf b-gcc; mkdir b-gcc; cd b-gcc
  CC=$HOSTCC CXX=$HOSTCXX AR=$TARGET_HOST-ar RANLIB=$TARGET_HOST-ranlib \
  CC_FOR_BUILD=gcc CXX_FOR_BUILD=g++ CFLAGS_FOR_BUILD="-O2" CXXFLAGS_FOR_BUILD="-O2 -std=gnu++98" \
  CFLAGS="-O2" CXXFLAGS="-O2" LDFLAGS="-static" \
  AR_FOR_TARGET=avr-ar AS_FOR_TARGET=avr-as LD_FOR_TARGET=avr-ld NM_FOR_TARGET=avr-nm \
  OBJDUMP_FOR_TARGET=avr-objdump RANLIB_FOR_TARGET=avr-ranlib STRIP_FOR_TARGET=avr-strip \
  GCC_FOR_TARGET=avr-gcc CC_FOR_TARGET=avr-gcc CXX_FOR_TARGET=avr-g++ \
    "../$GCCTREE/configure" --host=$TARGET_HOST --build=x86_64-linux-gnu --target=avr \
    --prefix=$PREFIX --enable-languages=c,c++ --disable-nls --disable-libssp --disable-libcc1 \
    --disable-lto --disable-plugin --disable-shared --with-dwarf2 --with-avrlibc=yes \
    --disable-libstdcxx --disable-libquadmath --disable-bootstrap \
    --with-gmp="$HOSTPREFIX" --with-mpfr="$HOSTPREFIX" --with-mpc="$HOSTPREFIX" \
    --without-isl --without-zstd \
    --with-pkgversion="Arduino-Android" MAKEINFO=true
  make -j"$JOBS" MAKEINFO=true all-gcc
  make MAKEINFO=true DESTDIR="$STAGE" install-gcc
  cd ..
fi

# --- natijani yig'ish ---
rm -rf "$OUT"; mkdir -p "$OUT/exe" "$OUT/sysroot"
GV=$(ls "$STAGE$PREFIX/libexec/gcc/avr")
cp "$STAGE$PREFIX/bin/avr-gcc"            "$OUT/exe/avr-gcc"
cp "$STAGE$PREFIX/bin/avr-g++"            "$OUT/exe/avr-g++"
cp "$STAGE$PREFIX/libexec/gcc/avr/$GV/cc1"      "$OUT/exe/cc1"
cp "$STAGE$PREFIX/libexec/gcc/avr/$GV/cc1plus"  "$OUT/exe/cc1plus"
cp "$STAGE$PREFIX/libexec/gcc/avr/$GV/collect2" "$OUT/exe/collect2"
for t in as ld ar objcopy size; do cp "$STAGE$PREFIX/bin/avr-$t" "$OUT/exe/avr-$t"; done
chmod +x "$OUT"/exe/*   # bog'lashda -s bilan allaqachon "strip" qilingan

# sysroot: Ubuntu gcc-avr / avr-libc paketlaridan (nishon kutubxonalari host'ga bog'liq emas)
S="$OUT/sysroot"
mkdir -p "$S/lib/gcc/avr/$GV" "$S/avr/lib" "$S/avr/include"
cp -r "/usr/lib/gcc/avr/$GV/include"      "$S/lib/gcc/avr/$GV/"
cp -r "/usr/lib/gcc/avr/$GV/include-fixed" "$S/lib/gcc/avr/$GV/" 2>/dev/null || true
cp -r "/usr/lib/gcc/avr/$GV/device-specs" "$S/lib/gcc/avr/$GV/"
cp    "/usr/lib/gcc/avr/$GV/libgcc.a" "/usr/lib/gcc/avr/$GV/libgcov.a" "$S/lib/gcc/avr/$GV/" 2>/dev/null || true
for m in avr5 avr6; do
  mkdir -p "$S/lib/gcc/avr/$GV/$m" "$S/avr/lib/$m"
  cp "/usr/lib/gcc/avr/$GV/$m/"*.a "$S/lib/gcc/avr/$GV/$m/"
  cp -r "/usr/lib/avr/lib/$m/"* "$S/avr/lib/$m/"
done
cp -r /usr/lib/avr/include/* "$S/avr/include/"
cp -r "$STAGE$PREFIX/avr/lib/ldscripts" "$S/avr/lib/"
echo "$GV" > "$S/GCC_VERSION"
echo "OK: $OUT"; ls -la "$OUT/exe"; du -sh "$S"
