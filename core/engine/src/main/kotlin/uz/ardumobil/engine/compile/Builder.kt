package uz.ardumobil.engine.compile

import uz.ardumobil.engine.sketch.SketchPreprocessor
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Tashqi dastur natijasi. */
data class ProcResult(val exitCode: Int, val output: String)

fun interface ProcessRunner {
    fun run(cmd: List<String>, env: Map<String, String>, workDir: File): ProcResult
}

/** Oddiy JVM / Android ProcessBuilder. */
class JvmProcessRunner : ProcessRunner {
    override fun run(cmd: List<String>, env: Map<String, String>, workDir: File): ProcResult {
        val pb = ProcessBuilder(cmd).directory(workDir).redirectErrorStream(true)
        pb.environment().putAll(env)
        val p = pb.start()
        val out = p.inputStream.bufferedReader().readText()
        val code = p.waitFor()
        return ProcResult(code, out)
    }
}

data class SketchSource(val dir: File, val mainName: String)

data class BuildConfig(
    val board: Board,
    val toolchain: Toolchain,
    /** .../cores/arduino */
    val coreDir: File,
    /** .../variants */
    val variantsDir: File,
    val libraryIndex: LibraryIndex,
    val buildDir: File,
    val cacheDir: File,
    val tmpDir: File,
    val parallel: Int = 2,
)

data class BuildResult(
    val success: Boolean,
    val hex: File?,
    val flashUsed: Int,
    val ramUsed: Int,
    val diagnostics: List<Diagnostic>,
    val log: String,
)

interface BuildListener {
    fun onStage(text: String) {}
    fun onLog(text: String) {}
}

class Builder(private val runner: ProcessRunner = JvmProcessRunner()) {

    fun build(sketch: SketchSource, cfg: BuildConfig, listener: BuildListener = object : BuildListener {}): BuildResult {
        val log = StringBuilder()
        fun logLine(s: String) { log.append(s).append('\n'); listener.onLog(s) }
        val board = cfg.board
        val tc = cfg.toolchain
        val env = tc.env(cfg.tmpDir)
        cfg.tmpDir.mkdirs()
        val variantDir = File(cfg.variantsDir, board.variant)

        // --- 1. sketch fayllari ---
        listener.onStage("Sketch tayyorlanmoqda")
        val sketchBuild = File(cfg.buildDir, "sketch").apply { deleteRecursively(); mkdirs() }
        val allFiles = sketch.dir.listFiles()?.filter { it.isFile }?.sortedBy { it.name } ?: emptyList()
        val mainFile = File(sketch.dir, sketch.mainName + ".ino")
        if (!mainFile.isFile) return fail("Asosiy fayl topilmadi: ${mainFile.name}", log)
        val inos = listOf(mainFile) + allFiles.filter { it.extension == "ino" && it != mainFile }
        val pre = SketchPreprocessor().process(inos.map { SketchPreprocessor.InoFile(it.name, it.readText()) })
        val mainCpp = File(sketchBuild, mainFile.name + ".cpp")
        mainCpp.writeText(pre.cpp)
        val extraSources = ArrayList<File>()
        for (f in allFiles) {
            val ext = f.extension.lowercase()
            if (ext in setOf("h", "hpp", "c", "cpp", "s")) {
                val dst = File(sketchBuild, f.name); f.copyTo(dst, overwrite = true)
                if (ext != "h" && ext != "hpp") extraSources.add(dst)
            }
        }

        // --- 2. kutubxonalar ---
        val avrInclude = File(tc.root, "avr/include")
        val isCore: (String) -> Boolean = { h ->
            File(cfg.coreDir, h).isFile || File(variantDir, h).isFile || File(avrInclude, h).isFile ||
                File(sketch.dir, h).isFile
        }
        val libs = cfg.libraryIndex.resolve(inos.map { it.readText() } + extraSources.map { it.readText() }, isCore)
        if (libs.isNotEmpty()) logLine("Kutubxonalar: " + libs.joinToString(", ") { it.name })

        val includes = ArrayList<String>()
        includes += listOf("-I${cfg.coreDir.path}", "-I${variantDir.path}")
        for (l in libs) includes += "-I${l.includeDir.path}"

        val defs = listOf(
            "-mmcu=${board.mcu}", "-DF_CPU=${board.fcpu}L", "-DARDUINO=10819",
            "-D${board.boardDefine}", "-DARDUINO_ARCH_AVR",
        )
        val cFlags = listOf("-c", "-Os", "-w", "-std=gnu11", "-ffunction-sections", "-fdata-sections")
        val cxxFlags = listOf(
            "-c", "-Os", "-w", "-std=gnu++11", "-fpermissive", "-fno-exceptions", "-ffunction-sections",
            "-fdata-sections", "-fno-threadsafe-statics", "-Wno-error=narrowing",
        )
        val sFlags = listOf("-c", "-x", "assembler-with-cpp")

        fun compileCmd(src: File, obj: File, extraInc: List<String> = emptyList()): List<String> {
            val ext = src.extension.lowercase()
            val (exe, flags) = when (ext) {
                "c" -> tc.gcc to cFlags
                "s" -> tc.gcc to sFlags
                else -> tc.gxx to cxxFlags
            }
            return listOf(exe) + flags + defs + tc.pathFlags(board) + tc.includeFlags() + includes + extraInc + listOf(src.path, "-o", obj.path)
        }

        val failed = AtomicBoolean(false)
        val diagnostics = ArrayList<Diagnostic>()

        fun runCompile(jobs: List<Pair<File, File>>, extraInc: (File) -> List<String> = { emptyList() }, cacheable: Boolean): Boolean {
            if (jobs.isEmpty()) return true
            val pool = Executors.newFixedThreadPool(cfg.parallel.coerceIn(1, 8))
            try {
                val futures = jobs.map { (src, obj) ->
                    pool.submit(Callable {
                        if (failed.get()) return@Callable true
                        val cmd = compileCmd(src, obj, extraInc(src))
                        val stamp = File(obj.path + ".cmd")
                        val key = hash(cmd.joinToString("\u0000") + "\u0000" + src.readText())
                        if (cacheable && obj.isFile && stamp.isFile && stamp.readText() == key) return@Callable true
                        obj.parentFile?.mkdirs()
                        listener.onLog("  " + src.name)
                        val r = runner.run(cmd, env, cfg.buildDir)
                        synchronized(diagnostics) {
                            if (r.output.isNotBlank()) logLine(r.output.trimEnd())
                            diagnostics += DiagnosticParser.parse(r.output)
                        }
                        if (r.exitCode != 0) { failed.set(true); obj.delete(); false }
                        else { if (cacheable) stamp.writeText(key); true }
                    })
                }
                return futures.all { it.get() }
            } finally { pool.shutdown() }
        }

        // --- 3. sketch kompilyatsiya ---
        listener.onStage("Sketch kompilyatsiya qilinmoqda")
        val sketchObjs = (listOf(mainCpp) + extraSources).map { it to File(sketchBuild, it.name + ".o") }
        if (!runCompile(sketchObjs, { listOf("-I${sketchBuild.path}") }, cacheable = false)) {
            return BuildResult(false, null, 0, 0, diagnostics, log.toString())
        }

        // --- 4. kutubxonalar ---
        val libObjs = ArrayList<File>()
        if (libs.isNotEmpty()) {
            listener.onStage("Kutubxonalar kompilyatsiya qilinmoqda")
            val libCache = File(cfg.cacheDir, "libs/${board.id}")
            val jobs = ArrayList<Pair<File, File>>()
            for (l in libs) for (s in l.sources) {
                val rel = s.relativeTo(l.root).path.replace(File.separatorChar, '_')
                val o = File(libCache, "${l.name}/$rel.o"); jobs += s to o; libObjs += o
            }
            val libDirOf = libs.associateBy { it.root.path }
            if (!runCompile(jobs, { src ->
                    val lib = libDirOf.entries.firstOrNull { src.path.startsWith(it.key) }?.value
                    if (lib != null && File(lib.root, "utility").isDirectory) listOf("-I${File(lib.root, "utility").path}") else emptyList()
                }, cacheable = true)) {
                return BuildResult(false, null, 0, 0, diagnostics, log.toString())
            }
        }

        // --- 5. yadro (core.a, keshlanadi) ---
        val coreKey = hash(board.id + "|" + tc.gccVersion + "|" + cfg.coreDir.path + "|" + cxxFlags + cFlags + defs)
        val coreCache = File(cfg.cacheDir, "core/$coreKey")
        val coreA = File(coreCache, "core.a")
        if (!coreA.isFile) {
            listener.onStage("Arduino yadrosi kompilyatsiya qilinmoqda (faqat birinchi marta)")
            val coreSrc = (cfg.coreDir.listFiles()?.filter { it.isFile && LibraryIndex.isSource(it) } ?: emptyList()).sortedBy { it.name }
            val objDir = File(coreCache, "obj").apply { mkdirs() }
            val jobs = coreSrc.map { it to File(objDir, it.name + ".o") }
            if (!runCompile(jobs, cacheable = true)) return BuildResult(false, null, 0, 0, diagnostics, log.toString())
            val tmpA = File(coreCache, "core.a.tmp"); tmpA.delete()
            val r = runner.run(listOf(tc.ar, "rcs", tmpA.path) + jobs.map { it.second.path }, env, cfg.buildDir)
            if (r.exitCode != 0) { logLine(r.output); return fail("core.a yaratilmadi", log) }
            if (!tmpA.renameTo(coreA)) return fail("core.a saqlanmadi", log)
        }

        // --- 6. bog'lash ---
        listener.onStage("Bog'lanmoqda")
        val elf = File(cfg.buildDir, sketch.mainName + ".ino.elf")
        val hex = File(cfg.buildDir, sketch.mainName + ".ino.hex")
        elf.delete(); hex.delete()
        val link = listOf(tc.gcc, "-w", "-Os", "-fno-use-linker-plugin", "-Wl,--gc-sections", "-mmcu=${board.mcu}") + tc.pathFlags(board) + tc.linkPathFlags(board) +
            listOf("-o", elf.path) + sketchObjs.map { it.second.path } + libObjs.map { it.path } + listOf(coreA.path, "-lm")
        val lr = runner.run(link, env, cfg.buildDir)
        if (lr.output.isNotBlank()) logLine(lr.output.trimEnd())
        diagnostics += DiagnosticParser.parse(lr.output)
        if (lr.exitCode != 0 || !elf.isFile) return BuildResult(false, null, 0, 0, diagnostics, log.toString())

        val oc = runner.run(listOf(tc.objcopy, "-O", "ihex", "-R", ".eeprom", elf.path, hex.path), env, cfg.buildDir)
        if (oc.exitCode != 0 || !hex.isFile) { logLine(oc.output); return fail("HEX yaratilmadi", log, diagnostics) }

        val sz = runner.run(listOf(tc.size, "-A", elf.path), env, cfg.buildDir)
        val (flash, ram) = SizeParser.parse(sz.output)
        logLine("Xotira: ${flash} bayt / ${board.flashMax} (${flash * 100 / board.flashMax}%), RAM: $ram bayt / ${board.ramMax}")
        if (flash > board.flashMax) {
            return fail("Sketch juda katta: $flash bayt, ruxsat ${board.flashMax} bayt", log, diagnostics)
        }
        return BuildResult(true, hex, flash, ram, diagnostics, log.toString())
    }

    private fun fail(msg: String, log: StringBuilder, diags: List<Diagnostic> = emptyList()): BuildResult {
        log.append(msg).append('\n')
        return BuildResult(false, null, 0, 0, diags + Diagnostic(null, 0, 0, Severity.ERROR, msg), log.toString())
    }

    companion object {
        fun hash(s: String): String {
            val md = MessageDigest.getInstance("SHA-1")
            return md.digest(s.toByteArray()).joinToString("") { "%02x".format(it) }.take(16)
        }
    }
}

object SizeParser {
    /** `avr-size -A` chiqishidan (flash, ram). */
    fun parse(out: String): Pair<Int, Int> {
        var text = 0; var data = 0; var bss = 0
        for (line in out.lines()) {
            val p = line.trim().split(Regex("\\s+"))
            if (p.size < 2) continue
            val v = p[1].toIntOrNull() ?: continue
            when (p[0]) {
                ".text" -> text = v
                ".data" -> data = v
                ".bss" -> bss = v
            }
        }
        return (text + data) to (data + bss)
    }
}
