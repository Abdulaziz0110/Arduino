package uz.ardumobil.app.core

import android.content.Context
import android.os.Build
import android.system.Os
import uz.ardumobil.app.data.ZipUtil
import uz.ardumobil.engine.compile.Toolchain
import uz.ardumobil.engine.compile.ToolchainLayout
import java.io.File

/**
 * avr-gcc ni ishga tayyorlaydi:
 *  - bajariladigan fayllar APK ichida lib*.so nomi bilan keladi va Android ularni nativeLibraryDir ga chiqaradi
 *    (Android 10+ da faqat shu papkadagi fayllarni ishga tushirish mumkin);
 *  - sarlavha/kutubxonalar assets/toolchain/sysroot.zip dan ochiladi;
 *  - gcc kutgan papka tuzilmasi symlinklar bilan yasaladi.
 */
class ToolchainInstaller(private val context: Context) {

    sealed interface State {
        data object NotInstalled : State
        data class Installing(val step: String, val progress: Float) : State
        data class Ready(val toolchain: Toolchain, val arduinoDir: File) : State
        data class Failed(val reason: Reason, val detail: String) : State
    }

    enum class Reason { UNSUPPORTED_ABI, MISSING_BINARIES, MISSING_ASSETS, IO_ERROR, SELF_TEST }

    val root: File get() = File(context.filesDir, "toolchain")
    val arduinoDir: File get() = File(context.filesDir, "arduino/avr")
    private val stamp: File get() = File(context.filesDir, "toolchain.stamp")

    private val nativeDir: File get() = File(context.applicationInfo.nativeLibraryDir)

    private val executables = ToolchainLayout.executables

    private fun assetVersion(): String? = runCatching {
        context.assets.open("toolchain/version.txt").bufferedReader().readText().trim()
    }.getOrNull()

    fun isInstalled(): Boolean {
        val v = assetVersion() ?: return false
        return stamp.isFile && stamp.readText().trim() == v + "|" + nativeDir.path && linksValid()
    }

    private fun linksValid(): Boolean {
        val tc = Toolchain.fromRoot(root)
        return executables.keys.all { File(root, resolveKey(it, tc.gccVersion)).exists() } &&
            File(arduinoDir, "cores/arduino/Arduino.h").isFile
    }

    private fun resolveKey(key: String, gccVersion: String) = ToolchainLayout.path(key, gccVersion)

    fun currentState(): State = if (isInstalled()) State.Ready(Toolchain.fromRoot(root), arduinoDir) else State.NotInstalled

    /** Uzoq ish: fon oqimida chaqiring. */
    fun install(onProgress: (State.Installing) -> Unit): State {
        if (Build.SUPPORTED_64_BIT_ABIS.none { it == "arm64-v8a" }) {
            return State.Failed(Reason.UNSUPPORTED_ABI, Build.SUPPORTED_ABIS.joinToString())
        }
        val missing = executables.values.filter { !File(nativeDir, it).isFile }
        if (missing.isNotEmpty()) return State.Failed(Reason.MISSING_BINARIES, missing.joinToString())
        val version = assetVersion() ?: return State.Failed(Reason.MISSING_ASSETS, "toolchain/version.txt")
        return try {
            stamp.delete()
            onProgress(State.Installing("sysroot", 0.05f))
            root.deleteRecursively()
            var n = 0
            context.assets.open("toolchain/sysroot.zip").use { ZipUtil.unzip(it, root) { n++; if (n % 50 == 0) onProgress(State.Installing("sysroot", (0.05f + n / 1400f).coerceAtMost(0.7f))) } }
            onProgress(State.Installing("core", 0.75f))
            arduinoDir.deleteRecursively()
            context.assets.open("arduino/avr-core.zip").use { ZipUtil.unzip(it, arduinoDir) }
            onProgress(State.Installing("links", 0.9f))
            val tc = Toolchain.fromRoot(root)
            for ((key, lib) in executables) {
                val link = File(root, resolveKey(key, tc.gccVersion))
                link.parentFile?.mkdirs()
                link.delete()
                Os.symlink(File(nativeDir, lib).path, link.path)
            }
            onProgress(State.Installing("test", 0.95f))
            val test = selfTest(tc)
            if (test != null) return State.Failed(Reason.SELF_TEST, test)
            stamp.writeText(version + "|" + nativeDir.path)
            State.Ready(tc, arduinoDir)
        } catch (e: Exception) {
            State.Failed(Reason.IO_ERROR, e.message ?: e.javaClass.simpleName)
        }
    }

    /** null = hammasi joyida */
    fun selfTest(tc: Toolchain): String? = try {
        val tmp = File(context.cacheDir, "tmp").apply { mkdirs() }
        val pb = ProcessBuilder(tc.gcc, "--version").redirectErrorStream(true)
        pb.environment().putAll(tc.env(tmp))
        val p = pb.start()
        val out = p.inputStream.bufferedReader().readText()
        if (p.waitFor() == 0 && out.contains("avr-gcc")) null else out.take(500)
    } catch (e: Exception) {
        e.message ?: e.javaClass.simpleName
    }

    fun gccVersionText(): String? = runCatching {
        val tc = Toolchain.fromRoot(root)
        val tmp = File(context.cacheDir, "tmp").apply { mkdirs() }
        val pb = ProcessBuilder(tc.gcc, "--version").redirectErrorStream(true)
        pb.environment().putAll(tc.env(tmp))
        pb.start().inputStream.bufferedReader().readLine()
    }.getOrNull()
}
