package uz.ardumobil.app.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AppSettings(
    val boardId: String = "nano_old",
    val fontSize: Int = 14,
    val verifyAfterUpload: Boolean = true,
    val monitorBaud: Int = 9600,
    val lineEnding: LineEnding = LineEnding.NL,
    val jobs: Int = 2,
    val lastSketch: String? = null,
    val autoMonitor: Boolean = false,
)

enum class LineEnding(val bytes: String) { NONE(""), NL("\n"), CR("\r"), CRLF("\r\n") }

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(read())
    val state: StateFlow<AppSettings> = _state.asStateFlow()

    private fun read() = AppSettings(
        boardId = prefs.getString("board", "nano_old") ?: "nano_old",
        fontSize = prefs.getInt("font", 14),
        verifyAfterUpload = prefs.getBoolean("verify", true),
        monitorBaud = prefs.getInt("baud", 9600),
        lineEnding = runCatching { LineEnding.valueOf(prefs.getString("eol", "NL") ?: "NL") }.getOrDefault(LineEnding.NL),
        jobs = prefs.getInt("jobs", (Runtime.getRuntime().availableProcessors()).coerceIn(1, 4)),
        lastSketch = prefs.getString("last", null),
        autoMonitor = prefs.getBoolean("automon", false),
    )

    fun update(block: (AppSettings) -> AppSettings) {
        val n = block(_state.value)
        prefs.edit()
            .putString("board", n.boardId)
            .putInt("font", n.fontSize)
            .putBoolean("verify", n.verifyAfterUpload)
            .putInt("baud", n.monitorBaud)
            .putString("eol", n.lineEnding.name)
            .putInt("jobs", n.jobs)
            .putString("last", n.lastSketch)
            .putBoolean("automon", n.autoMonitor)
            .apply()
        _state.value = n
    }
}
