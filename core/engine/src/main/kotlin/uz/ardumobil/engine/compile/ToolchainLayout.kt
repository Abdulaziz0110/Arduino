package uz.ardumobil.engine.compile

/**
 * APK ichidagi bajariladigan fayllar (jniLibs/arm64-v8a/lib*.so) va ular
 * toolchain papkasida qaysi nom bilan turishi kerakligi.
 */
object ToolchainLayout {
    /** toolchain ichidagi yo'l -> lib fayl nomi. "{V}" - gcc versiyasi. */
    val executables: Map<String, String> = linkedMapOf(
        "bin/avr-gcc" to "libavrgcc.so",
        "bin/avr-g++" to "libavrgxx.so",
        "bin/avr-ar" to "libavrar.so",
        "bin/avr-objcopy" to "libavrobjcopy.so",
        "bin/avr-size" to "libavrsize.so",
        "avr/bin/as" to "libavras.so",
        "avr/bin/ld" to "libavrld.so",
        "libexec/gcc/avr/{V}/cc1" to "libcc1.so",
        "libexec/gcc/avr/{V}/cc1plus" to "libcc1plus.so",
        "libexec/gcc/avr/{V}/collect2" to "libcollect2.so",
    )

    fun path(key: String, gccVersion: String) = key.replace("{V}", gccVersion)
}
