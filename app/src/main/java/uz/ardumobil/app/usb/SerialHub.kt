package uz.ardumobil.app.usb

import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.util.SerialInputOutputManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CodingErrorAction

sealed interface MonitorState {
    data object Closed : MonitorState
    data object Connecting : MonitorState
    data class Open(val port: PortInfo, val baud: Int) : MonitorState
    data class Failed(val reason: PortError, val detail: String = "") : MonitorState
}

enum class PortError { NO_DEVICE, NO_PERMISSION, OPEN_FAILED, LOST }

/** Bitta USB portni Serial monitor va yuklash o'rtasida bo'lishadi. */
class SerialHub(private val ports: UsbPorts, private val scope: CoroutineScope) {
    private val mutex = Mutex()
    private val _state = MutableStateFlow<MonitorState>(MonitorState.Closed)
    val state: StateFlow<MonitorState> = _state.asStateFlow()

    private val _text = MutableStateFlow("")
    val text: StateFlow<String> = _text.asStateFlow()

    private var port: UsbSerialPort? = null
    private var io: SerialInputOutputManager? = null
    private var lastDevice: String? = null
    private var lastBaud = 9600

    private val decoder = Charsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPLACE)
        .onUnmappableCharacter(CodingErrorAction.REPLACE)
    private val pendingBytes = ByteBuffer.allocate(16)
    private val sb = StringBuilder()

    @Volatile private var ignoreUntil = 0L

    private fun appendBytes(data: ByteArray) {
        // Ulanganda Nano qayta yonadi: bootloader shovqinini tashlab yuboramiz
        if (android.os.SystemClock.uptimeMillis() < ignoreUntil) return
        synchronized(sb) {
            val input = ByteBuffer.allocate(pendingBytes.position() + data.size)
            pendingBytes.flip(); input.put(pendingBytes); pendingBytes.clear()
            input.put(data); input.flip()
            val out = CharBuffer.allocate(input.remaining() + 4)
            decoder.decode(input, out, false)
            if (input.hasRemaining() && input.remaining() <= pendingBytes.capacity()) pendingBytes.put(input)
            out.flip()
            for (c in out) if (c == '\n' || c == '\t' || (c >= ' ' && c != '\uFFFD' && c != '\u007F')) sb.append(c)
            if (sb.length > MAX_CHARS) sb.delete(0, sb.length - MAX_CHARS)
            _text.value = sb.toString()
        }
    }

    fun appendInfo(line: String) {
        synchronized(sb) {
            sb.append(line).append('\n')
            if (sb.length > MAX_CHARS) sb.delete(0, sb.length - MAX_CHARS)
            _text.value = sb.toString()
        }
    }

    fun clear() { synchronized(sb) { sb.setLength(0); _text.value = "" } }

    suspend fun open(deviceName: String?, baud: Int) = mutex.withLock { openLocked(deviceName, baud) }

    private suspend fun openLocked(deviceName: String?, baud: Int) {
        closeLocked()
        _state.value = MonitorState.Connecting
        when (val r = ports.open(deviceName, baud)) {
            is UsbPorts.OpenResult.Ok -> {
                port = r.port
                synchronized(sb) { decoder.reset(); pendingBytes.clear() }
                ignoreUntil = android.os.SystemClock.uptimeMillis() + NOISE_MS
                lastDevice = r.info.deviceName
                lastBaud = baud
                val mgr = SerialInputOutputManager(r.port, object : SerialInputOutputManager.Listener {
                    override fun onNewData(data: ByteArray) { appendBytes(data) }
                    override fun onRunError(e: Exception) {
                        scope.launch { mutex.withLock { if (port === r.port) { closeLocked(); _state.value = MonitorState.Failed(PortError.LOST, e.message ?: "") } } }
                    }
                })
                io = mgr
                mgr.start()
                _state.value = MonitorState.Open(r.info, baud)
            }
            UsbPorts.OpenResult.NoDevice -> _state.value = MonitorState.Failed(PortError.NO_DEVICE)
            UsbPorts.OpenResult.NoPermission -> _state.value = MonitorState.Failed(PortError.NO_PERMISSION)
            is UsbPorts.OpenResult.Error -> _state.value = MonitorState.Failed(PortError.OPEN_FAILED, r.message)
        }
    }

    suspend fun close() = mutex.withLock { closeLocked(); _state.value = MonitorState.Closed }

    private fun closeLocked() {
        io?.let { runCatching { it.stop() } }
        io = null
        port?.let { runCatching { it.close() } }
        port = null
    }

    suspend fun send(text: String): Boolean = withContext(Dispatchers.IO) {
        val p = port ?: return@withContext false
        runCatching { p.write(text.toByteArray(), 1000) }.isSuccess
    }

    sealed interface Exclusive<out T> {
        data class Ok<T>(val value: T) : Exclusive<T>
        data class Failed(val reason: PortError, val detail: String = "") : Exclusive<Nothing>
    }

    /**
     * Portni monitor'dan vaqtincha olib, block ni bajaradi. Monitor ochiq bo'lgan bo'lsa,
     * keyin qayta ochiladi.
     */
    suspend fun <T> exclusive(deviceName: String?, baud: Int, openMonitorBaud: Int?, block: (UsbSerialPort, PortInfo) -> T): Exclusive<T> =
        mutex.withLock {
            val wasOpen = _state.value is MonitorState.Open
            val monitorBaud = lastBaud
            closeLocked()
            var error: Throwable? = null
            val res: Exclusive<T>? = when (val r = ports.open(deviceName ?: lastDevice, baud)) {
                is UsbPorts.OpenResult.Ok -> try {
                    Exclusive.Ok(withContext(Dispatchers.IO) { block(r.port, r.info) })
                } catch (t: Throwable) {
                    error = t; null
                } finally {
                    runCatching { r.port.close() }
                }
                UsbPorts.OpenResult.NoDevice -> Exclusive.Failed(PortError.NO_DEVICE)
                UsbPorts.OpenResult.NoPermission -> Exclusive.Failed(PortError.NO_PERMISSION)
                is UsbPorts.OpenResult.Error -> Exclusive.Failed(PortError.OPEN_FAILED, r.message)
            }
            if (wasOpen || openMonitorBaud != null) {
                kotlinx.coroutines.delay(300)
                openLocked(deviceName ?: lastDevice, if (wasOpen) monitorBaud else openMonitorBaud ?: monitorBaud)
            } else {
                _state.value = MonitorState.Closed
            }
            error?.let { throw it }
            res ?: Exclusive.Failed(PortError.OPEN_FAILED)
        }

    companion object { const val MAX_CHARS = 60_000; const val NOISE_MS = 250L }
}
