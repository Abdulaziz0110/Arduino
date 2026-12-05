package uz.ardumobil.app.core

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import uz.ardumobil.app.usb.SerialHub
import uz.ardumobil.app.usb.UsbSerialLink
import uz.ardumobil.engine.compile.Board
import uz.ardumobil.engine.compile.BuildConfig
import uz.ardumobil.engine.compile.BuildListener
import uz.ardumobil.engine.compile.BuildResult
import uz.ardumobil.engine.compile.Builder
import uz.ardumobil.engine.compile.SketchSource
import uz.ardumobil.engine.upload.IntelHex
import uz.ardumobil.engine.upload.Stk500Uploader
import uz.ardumobil.engine.upload.UploadProgress
import java.io.File

class CompilerService(private val context: Context, private val c: AppContainer) {

    private val buildRoot get() = File(context.cacheDir, "build")
    private val cacheRoot get() = File(context.filesDir, "buildcache")

    sealed interface Outcome {
        data class Built(val result: BuildResult) : Outcome
        data object ToolchainNotReady : Outcome
    }

    suspend fun build(sketchName: String, board: Board, listener: BuildListener): Outcome = withContext(Dispatchers.IO) {
        val st = c.toolchain.value as? ToolchainInstaller.State.Ready ?: return@withContext Outcome.ToolchainNotReady
        val arduino = st.arduinoDir
        val cfg = BuildConfig(
            board = board,
            toolchain = st.toolchain,
            coreDir = File(arduino, "cores/arduino"),
            variantsDir = File(arduino, "variants"),
            libraryIndex = c.libraries.index(),
            buildDir = File(buildRoot, sketchName).apply { mkdirs() },
            cacheDir = cacheRoot,
            tmpDir = File(context.cacheDir, "tmp"),
            parallel = c.settings.state.value.jobs,
        )
        Outcome.Built(Builder().build(SketchSource(c.sketches.dir(sketchName), sketchName), cfg, listener))
    }

    fun clearCache() {
        cacheRoot.deleteRecursively()
        buildRoot.deleteRecursively()
    }

    /** HEX ni plataga yozadi. Xato bo'lsa UploadException otadi. */
    suspend fun upload(
        hex: File,
        board: Board,
        deviceName: String?,
        verify: Boolean,
        openMonitorBaud: Int?,
        progress: UploadProgress,
    ): SerialHub.Exclusive<Unit> {
        val image = withContext(Dispatchers.IO) { IntelHex.parse(hex.readText()) }
        return c.serialHub.exclusive(deviceName, board.uploadBaud, openMonitorBaud) { port, _ ->
            Stk500Uploader(UsbSerialLink(port)).upload(image, board.pageSize, board.signature, verify, progress)
        }
    }
}
