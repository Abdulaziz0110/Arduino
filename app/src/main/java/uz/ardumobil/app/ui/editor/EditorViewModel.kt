package uz.ardumobil.app.ui.editor

import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uz.ardumobil.app.R
import uz.ardumobil.app.core.AppContainer
import uz.ardumobil.app.core.CompilerService
import uz.ardumobil.app.data.SketchFile
import uz.ardumobil.app.usb.PortError
import uz.ardumobil.app.usb.SerialHub
import uz.ardumobil.engine.compile.Boards
import uz.ardumobil.engine.compile.BuildListener
import uz.ardumobil.engine.compile.Diagnostic
import uz.ardumobil.engine.compile.Severity
import uz.ardumobil.engine.upload.IntelHex
import uz.ardumobil.engine.upload.UploadException
import java.io.File

enum class LineKind { INFO, OK, WARN, ERROR, STAGE }

data class ConsoleLine(val id: Long, val text: String, val kind: LineKind)

enum class Busy { NONE, BUILDING, UPLOADING }

data class EditorUi(
    val sketch: String? = null,
    val fileNames: List<String> = emptyList(),
    val current: Int = 0,
    val dirty: Set<String> = emptySet(),
    val busy: Busy = Busy.NONE,
    val stage: String = "",
    val progress: Float = -1f,
    val console: List<ConsoleLine> = emptyList(),
    val diagnostics: List<Diagnostic> = emptyList(),
    val flashUsed: Int = 0,
    val ramUsed: Int = 0,
    val lastOk: Boolean? = null,
)

/** UI ga bir martalik xabar (string resurs + argumentlar). */
data class UiMessage(@StringRes val res: Int, val args: List<Any> = emptyList())

data class JumpTo(val file: String, val line: Int, val seq: Long)

class EditorViewModel(private val c: AppContainer) : ViewModel() {

    private val _ui = MutableStateFlow(EditorUi())
    val ui: StateFlow<EditorUi> = _ui.asStateFlow()

    private val _text = MutableStateFlow(TextFieldValue(""))
    val text: StateFlow<TextFieldValue> = _text.asStateFlow()

    private val _messages = MutableSharedFlow<UiMessage>(extraBufferCapacity = 8)
    val messages: SharedFlow<UiMessage> = _messages.asSharedFlow()

    private val _jump = MutableStateFlow<JumpTo?>(null)
    val jump: StateFlow<JumpTo?> = _jump.asStateFlow()

    /** fayl nomi -> matn (joriy fayl uchun _text dan olinadi) */
    private val contents = LinkedHashMap<String, TextFieldValue>()
    private val undo = HashMap<String, ArrayDeque<String>>()
    private val redo = HashMap<String, ArrayDeque<String>>()
    private var lastUndoPush = 0L
    private var lineSeq = 0L
    private var jumpSeq = 0L
    private var lastHex: File? = null

    init {
        val last = c.settings.state.value.lastSketch
        val name = if (last != null && c.sketches.exists(last)) last else c.sketches.list().firstOrNull()?.name ?: c.sketches.create()
        open(name)
    }

    // ---------------- fayllar ----------------

    fun open(name: String) {
        saveNow()
        val files = runCatching { c.sketches.load(name) }.getOrDefault(emptyList())
        if (files.isEmpty()) return
        contents.clear(); undo.clear(); redo.clear()
        for (f in files) contents[f.name] = TextFieldValue(f.text)
        _ui.update {
            EditorUi(sketch = name, fileNames = files.map { it.name }, current = 0)
        }
        _text.value = contents[files[0].name] ?: TextFieldValue("")
        lastHex = null
        c.settings.update { it.copy(lastSketch = name) }
    }

    fun selectFile(index: Int) {
        val ui = _ui.value
        if (index !in ui.fileNames.indices || index == ui.current) return
        contents[ui.fileNames[ui.current]] = _text.value
        _ui.update { it.copy(current = index) }
        _text.value = contents[ui.fileNames[index]] ?: TextFieldValue("")
    }

    private fun currentName(): String? = _ui.value.let { it.fileNames.getOrNull(it.current) }

    fun onTextChange(v: TextFieldValue) {
        val old = _text.value
        if (v.text == old.text) { _text.value = v; return }
        val name = currentName() ?: return
        val now = System.currentTimeMillis()
        if (now - lastUndoPush > 700 || kotlin.math.abs(v.text.length - old.text.length) > 1) {
            val st = undo.getOrPut(name) { ArrayDeque() }
            st.addLast(old.text)
            if (st.size > 200) st.removeAt(0)
            redo[name]?.clear()
            lastUndoPush = now
        }
        _text.value = autoIndent(old, v)
        _ui.update { it.copy(dirty = it.dirty + name) }
    }

    /** Enter bosilganda oldingi qator chekinishini saqlaydi, '{' dan keyin 2 bo'shliq qo'shadi. */
    private fun autoIndent(old: TextFieldValue, new: TextFieldValue): TextFieldValue {
        if (new.text.length != old.text.length + 1) return new
        val pos = new.selection.start
        if (pos <= 0 || !new.selection.collapsed || new.text[pos - 1] != '\n') return new
        val lineStart = new.text.lastIndexOf('\n', pos - 2).let { if (it < 0) 0 else it + 1 }
        val prevLine = new.text.substring(lineStart, pos - 1)
        var indent = prevLine.takeWhile { it == ' ' || it == '\t' }
        if (prevLine.trimEnd().endsWith("{")) indent += "  "
        if (indent.isEmpty()) return new
        val t = new.text.substring(0, pos) + indent + new.text.substring(pos)
        return TextFieldValue(t, TextRange(pos + indent.length))
    }

    fun insert(s: String) {
        val v = _text.value
        val start = minOf(v.selection.start, v.selection.end)
        val end = maxOf(v.selection.start, v.selection.end)
        val t = v.text.substring(0, start) + s + v.text.substring(end)
        onTextChange(TextFieldValue(t, TextRange(start + s.length)))
    }

    fun undo() {
        val name = currentName() ?: return
        val st = undo[name] ?: return
        if (st.isEmpty()) return
        val prev = st.removeAt(st.size - 1)
        redo.getOrPut(name) { ArrayDeque() }.addLast(_text.value.text)
        _text.value = TextFieldValue(prev, TextRange(prev.length.coerceAtMost(_text.value.selection.start)))
        _ui.update { it.copy(dirty = it.dirty + name) }
    }

    fun redo() {
        val name = currentName() ?: return
        val st = redo[name] ?: return
        if (st.isEmpty()) return
        val next = st.removeAt(st.size - 1)
        undo.getOrPut(name) { ArrayDeque() }.addLast(_text.value.text)
        _text.value = TextFieldValue(next, TextRange(next.length.coerceAtMost(_text.value.selection.start)))
        _ui.update { it.copy(dirty = it.dirty + name) }
    }

    fun saveNow(): Boolean {
        val ui = _ui.value
        val sketch = ui.sketch ?: return false
        currentName()?.let { contents[it] = _text.value }
        if (ui.dirty.isEmpty()) return true
        return try {
            c.sketches.save(sketch, ui.fileNames.map { SketchFile(it, contents[it]?.text ?: "") })
            _ui.update { it.copy(dirty = emptySet()) }
            true
        } catch (e: Exception) {
            _messages.tryEmit(UiMessage(R.string.msg_save_failed, listOf(e.message ?: "")))
            false
        }
    }

    fun addFile(fileName: String): Boolean {
        val sketch = _ui.value.sketch ?: return false
        if (!c.sketches.isValidFileName(fileName) || fileName in contents.keys) return false
        saveNow()
        c.sketches.save(sketch, listOf(SketchFile(fileName, "")))
        contents[fileName] = TextFieldValue("")
        _ui.update { it.copy(fileNames = it.fileNames + fileName) }
        selectFile(_ui.value.fileNames.size - 1)
        return true
    }

    fun deleteCurrentFile() {
        val ui = _ui.value
        val sketch = ui.sketch ?: return
        if (ui.current == 0) return
        val name = ui.fileNames[ui.current]
        c.sketches.deleteFile(sketch, name)
        contents.remove(name)
        _ui.update { it.copy(fileNames = it.fileNames - name, current = 0, dirty = it.dirty - name) }
        _text.value = contents[ui.fileNames[0]] ?: TextFieldValue("")
    }

    fun newSketch() { saveNow(); open(c.sketches.create()) }

    fun renameSketch(newName: String): Boolean {
        val old = _ui.value.sketch ?: return false
        saveNow()
        if (!c.sketches.rename(old, newName)) return false
        open(newName)
        return true
    }

    fun exportSketch(uri: Uri) {
        val s = _ui.value.sketch ?: return
        saveNow()
        viewModelScope.launch(Dispatchers.IO) {
            val ok = runCatching { c.sketches.export(s, uri) }.isSuccess
            _messages.tryEmit(UiMessage(if (ok) R.string.msg_exported else R.string.msg_export_failed))
        }
    }

    fun importIno(uri: Uri, displayName: String?) {
        viewModelScope.launch {
            val name = withContext(Dispatchers.IO) { runCatching { c.sketches.importIno(uri, displayName) }.getOrNull() }
            if (name == null) _messages.tryEmit(UiMessage(R.string.msg_import_failed)) else open(name)
        }
    }

    fun exportHex(uri: Uri) {
        val hex = lastHex
        if (hex == null || !hex.isFile) { _messages.tryEmit(UiMessage(R.string.msg_no_hex)); return }
        viewModelScope.launch(Dispatchers.IO) {
            val ok = runCatching { c.app.contentResolver.openOutputStream(uri, "wt")?.use { it.write(hex.readBytes()) } ?: error("w") }.isSuccess
            _messages.tryEmit(UiMessage(if (ok) R.string.msg_exported else R.string.msg_export_failed))
        }
    }

    fun isMultiFile() = _ui.value.fileNames.size > 1

    // ---------------- konsol ----------------

    private fun log(text: String, kind: LineKind = LineKind.INFO) {
        val lines = text.split('\n').filter { it.isNotBlank() }.map { ConsoleLine(lineSeq++, it, kindOf(it, kind)) }
        if (lines.isEmpty()) return
        _ui.update { s ->
            val all = s.console + lines
            s.copy(console = if (all.size > 600) all.takeLast(600) else all)
        }
    }

    private fun kindOf(line: String, def: LineKind) = when {
        def != LineKind.INFO -> def
        line.contains(": error:") || line.contains("fatal error") || line.contains("undefined reference") -> LineKind.ERROR
        line.contains(": warning:") -> LineKind.WARN
        else -> def
    }

    fun clearConsole() { _ui.update { it.copy(console = emptyList(), diagnostics = emptyList()) } }

    fun jumpTo(d: Diagnostic) {
        val file = d.file ?: return
        val idx = _ui.value.fileNames.indexOf(file)
        if (idx < 0) return
        selectFile(idx)
        _jump.value = JumpTo(file, d.line, ++jumpSeq)
        // kursorni o'sha qatorga qo'yamiz
        val t = _text.value.text
        var off = 0
        var line = 1
        while (line < d.line && off < t.length) { val n = t.indexOf('\n', off); if (n < 0) break; off = n + 1; line++ }
        _text.value = _text.value.copy(selection = TextRange(off))
    }

    // ---------------- kompilyatsiya / yuklash ----------------

    private val listener = object : BuildListener {
        override fun onStage(text: String) {
            _ui.update { it.copy(stage = text) }
            log(text, LineKind.STAGE)
        }
        override fun onLog(text: String) { if (!text.startsWith("  ")) log(text) }
    }

    fun verify() { runBuild(upload = false) }

    fun upload() { runBuild(upload = true) }

    private fun runBuild(upload: Boolean) {
        if (_ui.value.busy != Busy.NONE) return
        val sketch = _ui.value.sketch ?: return
        if (!saveNow()) return
        val settings = c.settings.state.value
        val board = Boards.byId(settings.boardId)
        _ui.update { it.copy(busy = Busy.BUILDING, stage = "", progress = -1f, console = emptyList(), diagnostics = emptyList(), lastOk = null) }
        viewModelScope.launch {
            val started = System.currentTimeMillis()
            when (val o = c.compiler.build(sketch, board, listener)) {
                CompilerService.Outcome.ToolchainNotReady -> {
                    _ui.update { it.copy(busy = Busy.NONE, lastOk = false) }
                    _messages.tryEmit(UiMessage(R.string.msg_toolchain_not_ready))
                    c.ensureToolchain()
                }
                is CompilerService.Outcome.Built -> {
                    val r = o.result
                    val hex = r.hex
                    val diags = r.diagnostics.filter { it.severity != Severity.NOTE }
                    _ui.update { it.copy(diagnostics = diags, flashUsed = r.flashUsed, ramUsed = r.ramUsed) }
                    if (!r.success || hex == null) {
                        log(c.app.getString(R.string.log_build_failed), LineKind.ERROR)
                        _ui.update { it.copy(busy = Busy.NONE, lastOk = false, stage = c.app.getString(R.string.stage_failed)) }
                        diags.firstOrNull { it.severity == Severity.ERROR && it.file != null }?.let { jumpTo(it) }
                        return@launch
                    }
                    lastHex = hex
                    val sec = (System.currentTimeMillis() - started) / 100 / 10.0
                    log(c.app.getString(R.string.log_build_ok, sec.toString()), LineKind.OK)
                    if (!upload) {
                        _ui.update { it.copy(busy = Busy.NONE, lastOk = true, stage = c.app.getString(R.string.stage_compiled)) }
                    } else {
                        doUpload(hex, board, settings.verifyAfterUpload, if (settings.autoMonitor) settings.monitorBaud else null)
                    }
                }
            }
        }
    }

    private suspend fun doUpload(hex: File, board: uz.ardumobil.engine.compile.Board, verify: Boolean, monitorBaud: Int?) {
        _ui.update { it.copy(busy = Busy.UPLOADING, stage = c.app.getString(R.string.stage_uploading), progress = 0f) }
        log(c.app.getString(R.string.log_upload_start, board.uploadBaud), LineKind.STAGE)
        try {
            val res = c.compiler.upload(hex, board, c.usbPorts.ports.value.firstOrNull()?.deviceName, verify, monitorBaud) { stage, f ->
                _ui.update { it.copy(stage = stage, progress = f) }
            }
            when (res) {
                is SerialHub.Exclusive.Ok -> {
                    log(c.app.getString(R.string.log_upload_ok), LineKind.OK)
                    _ui.update { it.copy(busy = Busy.NONE, lastOk = true, progress = 1f, stage = c.app.getString(R.string.stage_uploaded)) }
                }
                is SerialHub.Exclusive.Failed -> {
                    val msg = when (res.reason) {
                        PortError.NO_DEVICE -> R.string.err_no_device
                        PortError.NO_PERMISSION -> R.string.err_no_permission
                        PortError.OPEN_FAILED, PortError.LOST -> R.string.err_open_failed
                    }
                    log(c.app.getString(msg) + if (res.detail.isNotBlank()) " (${res.detail})" else "", LineKind.ERROR)
                    _ui.update { it.copy(busy = Busy.NONE, lastOk = false, stage = c.app.getString(R.string.stage_failed)) }
                }
            }
        } catch (e: UploadException) {
            log(e.message ?: "", LineKind.ERROR)
            _ui.update { it.copy(busy = Busy.NONE, lastOk = false, stage = c.app.getString(R.string.stage_failed)) }
        } catch (e: IntelHex.HexException) {
            log(e.message ?: "", LineKind.ERROR)
            _ui.update { it.copy(busy = Busy.NONE, lastOk = false, stage = c.app.getString(R.string.stage_failed)) }
        } catch (e: Exception) {
            log(c.app.getString(R.string.err_usb_io, e.message ?: e.javaClass.simpleName), LineKind.ERROR)
            _ui.update { it.copy(busy = Busy.NONE, lastOk = false, stage = c.app.getString(R.string.stage_failed)) }
        }
    }

    override fun onCleared() { saveNow() }
}
