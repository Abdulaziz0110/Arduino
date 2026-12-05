package uz.ardumobil.engine

import org.junit.Assert.assertTrue
import org.junit.Test
import uz.ardumobil.engine.compile.BuildConfig
import uz.ardumobil.engine.compile.Boards
import uz.ardumobil.engine.compile.Builder
import uz.ardumobil.engine.compile.JvmProcessRunner
import uz.ardumobil.engine.compile.LibraryIndex
import uz.ardumobil.engine.compile.ProcResult
import uz.ardumobil.engine.compile.ProcessRunner
import uz.ardumobil.engine.compile.SketchSource
import uz.ardumobil.engine.compile.Toolchain
import uz.ardumobil.engine.compile.ToolchainLayout
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipInputStream

/**
 * Haqiqiy kompilyator bilan testlar. Muhit o'zgaruvchilari bo'lmasa o'tkazib yuboriladi:
 *  AVR_TOOLCHAIN_ROOT - tizim avr-gcc dan yasalgan Android-ga o'xshash papka (tools/mk-system-toolchain.sh)
 *  APP_MAIN_DIR       - app/src/main (ilovadagi aarch64 dasturlarni qemu orqali sinash uchun)
 */
class ToolchainIntegrationTest {

    private fun env(n: String) = System.getenv(n)?.takeIf { it.isNotBlank() }

    private fun sampleSketches(appMain: File?): List<File> {
        val ex = appMain?.let { File(it, "assets/examples") }
        if (ex != null && ex.isDirectory) return ex.listFiles().orEmpty().flatMap { it.listFiles().orEmpty().toList() }.sortedBy { it.name }
        return emptyList()
    }

    private fun unzip(zip: File, dest: File) {
        ZipInputStream(zip.inputStream()).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                val f = File(dest, e.name)
                if (e.isDirectory) f.mkdirs() else { f.parentFile.mkdirs(); f.outputStream().use { z.copyTo(it) } }
            }
        }
    }

    private fun buildAll(tc: Toolchain, arduino: File, sketches: List<File>, work: File, runner: ProcessRunner): Map<String, File> {
        val out = LinkedHashMap<String, File>()
        for (s in sketches) {
            val dst = File(work, "sk/${s.name}"); s.copyRecursively(dst, overwrite = true)
            val cfg = BuildConfig(
                Boards.NANO_OLD, tc, File(arduino, "cores/arduino"), File(arduino, "variants"),
                LibraryIndex(listOf(File(arduino, "libraries"))), File(work, "build/${s.name}"), File(work, "cache"), File(work, "tmp"), 2,
            )
            val r = Builder(runner).build(SketchSource(dst, s.name), cfg)
            assertTrue("${s.name} kompilyatsiya bo'lmadi:\n${r.log.takeLast(3000)}", r.success)
            assertTrue(r.flashUsed in 200..Boards.NANO_OLD.flashMax)
            out[s.name] = r.hex ?: error("hex yo'q")
        }
        return out
    }

    private fun installFromApp(appMain: File, base: File): Pair<Toolchain, File> {
        val native = File(base, "native").apply { mkdirs() }
        File(appMain, "jniLibs/arm64-v8a").listFiles().orEmpty().forEach { val d = File(native, it.name); it.copyTo(d, true); d.setExecutable(true) }
        val root = File(base, "toolchain")
        val arduino = File(base, "arduino")
        unzip(File(appMain, "assets/toolchain/sysroot.zip"), root)
        unzip(File(appMain, "assets/arduino/avr-core.zip"), arduino)
        val tc = Toolchain.fromRoot(root)
        for ((k, lib) in ToolchainLayout.executables) {
            val link = File(root, ToolchainLayout.path(k, tc.gccVersion)); link.parentFile.mkdirs()
            Files.createSymbolicLink(link.toPath(), File(native, lib).toPath())
        }
        return tc to arduino
    }

    @Test
    fun systemToolchainCompilesExamples() {
        val root = env("AVR_TOOLCHAIN_ROOT") ?: return
        val appMain = env("APP_MAIN_DIR")?.let { File(it) } ?: return
        val work = Files.createTempDirectory("sys").toFile()
        val arduino = File(work, "arduino").apply { unzip(File(appMain, "assets/arduino/avr-core.zip"), this) }
        val hexes = buildAll(Toolchain.fromRoot(File(root)), arduino, sampleSketches(appMain), work, JvmProcessRunner())
        assertTrue(hexes.isNotEmpty())
    }

    /** Ilovadagi aarch64 avr-gcc ni qemu da ishga tushirib, tizim avr-gcc bilan bayt-ma-bayt solishtiradi. */
    @Test
    fun bundledAarch64ToolchainMatchesSystem() {
        val appMain = env("APP_MAIN_DIR")?.let { File(it) } ?: return
        val sysRoot = env("AVR_TOOLCHAIN_ROOT") ?: return
        if (!File("/usr/bin/qemu-aarch64-static").exists()) return
        val work = Files.createTempDirectory("qemu").toFile()
        val (tc, arduino) = installFromApp(appMain, work)
        val sketches = sampleSketches(appMain).filter { it.name in setOf("Blink", "Servo_Burish", "QoriqchiSeyf", "Bluetooth_HC05") }
        val q = buildAll(tc, arduino, sketches, File(work, "q"), QemuRunner(tc.root))
        val s = buildAll(Toolchain.fromRoot(File(sysRoot)), arduino, sketches, File(work, "s"), JvmProcessRunner())
        for ((name, hex) in q) {
            assertTrue("$name: HEX farq qiladi", hex.readBytes().contentEquals(s.getValue(name).readBytes()))
        }
    }
}

/** aarch64 gcc: driver -### bilan buyruqlarni beradi, ularni birma-bir qemu da bajaramiz. */
class QemuRunner(private val tcRoot: File) : ProcessRunner {
    private val jvm = JvmProcessRunner()
    override fun run(cmd: List<String>, env: Map<String, String>, workDir: File): ProcResult {
        val exe = File(cmd[0]).name
        if (exe != "avr-gcc" && exe != "avr-g++") return jvm.run(listOf("qemu-aarch64-static") + cmd, env, workDir)
        val r = jvm.run(listOf("qemu-aarch64-static", cmd[0], "-###") + cmd.drop(1), env, workDir)
        if (r.exitCode != 0) return r
        val out = StringBuilder()
        for (line in r.output.lines()) {
            if (!line.startsWith(" /")) continue
            val toks = Regex("\"((?:[^\"\\\\]|\\\\.)*)\"|(\\S+)").findAll(line.trim())
                .map { m -> if (m.value.startsWith("\"")) m.groupValues[1].replace("\\\"", "\"") else m.groupValues[2] }.toMutableList()
            if (File(toks[0]).name == "collect2") toks[0] = File(tcRoot, "avr/bin/ld").path
            val rr = jvm.run(listOf("qemu-aarch64-static") + toks, env, workDir)
            out.append(rr.output)
            if (rr.exitCode != 0) return ProcResult(rr.exitCode, out.toString())
        }
        return ProcResult(0, out.toString())
    }
}
