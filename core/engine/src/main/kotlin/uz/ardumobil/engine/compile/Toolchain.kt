package uz.ardumobil.engine.compile

import java.io.File

/**
 * O'rnatilgan avr-gcc joylashuvi:
 *   root/bin/avr-gcc, avr-g++, avr-ar, avr-objcopy, avr-size
 *   root/libexec/gcc/avr/<V>/cc1, cc1plus, collect2
 *   root/avr/bin/as, ld
 *   root/lib/gcc/avr/<V>/{include,include-fixed,device-specs,<multilib>/libgcc.a}
 *   root/avr/{include,lib/<multilib>}
 * Kompilyator yo'llarini o'zi aniqlay olmasligi mumkin (Android'da fayllar symlink),
 * shuning uchun hamma yo'llar aniq beriladi.
 */
class Toolchain(val root: File, val gccVersion: String) {
    val gcc get() = File(root, "bin/avr-gcc").path
    val gxx get() = File(root, "bin/avr-g++").path
    val ar get() = File(root, "bin/avr-ar").path
    val objcopy get() = File(root, "bin/avr-objcopy").path
    val size get() = File(root, "bin/avr-size").path

    private val gccLib get() = File(root, "lib/gcc/avr/$gccVersion")
    private val libexec get() = File(root, "libexec/gcc/avr/$gccVersion")

    fun env(tmpDir: File): Map<String, String> = mapOf(
        "GCC_EXEC_PREFIX" to File(root, "lib/gcc").path + "/",
        "COMPILER_PATH" to listOf(libexec.path, File(root, "avr/bin").path).joinToString(":"),
        "TMPDIR" to tmpDir.path,
        "TMP" to tmpDir.path,
        "TEMP" to tmpDir.path,
        "LC_ALL" to "C",
    )

    /** Har bir gcc chaqiruviga qo'shiladigan yo'llar. */
    fun pathFlags(board: Board): List<String> = listOf(
        "-B${libexec.path}/",
        "-B${File(root, "avr/bin").path}/",
        "-B${gccLib.path}/",
        "-B${File(root, "avr/lib").path}/",
    )

    fun includeFlags(): List<String> = listOf(
        "-nostdinc",
        "-isystem", File(gccLib, "include").path,
        "-isystem", File(gccLib, "include-fixed").path,
        "-isystem", File(root, "avr/include").path,
    )

    fun linkPathFlags(board: Board): List<String> = listOf(
        "-L${File(gccLib, board.multilib).path}",
        "-L${File(root, "avr/lib/${board.multilib}").path}",
        "-L${gccLib.path}",
        // ld o'z skript papkasini symlink orqasidan topa olmaydi - standart skriptni aniq beramiz
        "-Wl,-T,${File(root, "avr/lib/ldscripts/${board.multilib}.xn").path}",
    )

    companion object {
        fun fromRoot(root: File): Toolchain {
            val v = File(root, "GCC_VERSION").takeIf { it.isFile }?.readText()?.trim()
                ?: File(root, "lib/gcc/avr").list()?.firstOrNull()
                ?: "7.3.0"
            return Toolchain(root, v)
        }
    }
}
