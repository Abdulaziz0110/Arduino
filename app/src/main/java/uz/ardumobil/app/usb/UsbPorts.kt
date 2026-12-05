package uz.ardumobil.app.usb

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import androidx.core.content.ContextCompat
import com.hoho.android.usbserial.driver.UsbSerialDriver
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

data class PortInfo(val deviceName: String, val title: String, val chip: String)

class UsbPorts(private val context: Context) {
    private val manager = context.getSystemService(Context.USB_SERVICE) as UsbManager
    private val _ports = MutableStateFlow<List<PortInfo>>(emptyList())
    val ports: StateFlow<List<PortInfo>> = _ports.asStateFlow()

    private val attachReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) { refresh() }
    }

    init {
        val f = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        ContextCompat.registerReceiver(context, attachReceiver, f, ContextCompat.RECEIVER_NOT_EXPORTED)
        refresh()
    }

    fun refresh() {
        _ports.value = drivers().map { it.toInfo() }
    }

    private fun drivers(): List<UsbSerialDriver> = runCatching { UsbSerialProber.getDefaultProber().findAllDrivers(manager) }.getOrDefault(emptyList())

    private fun UsbSerialDriver.toInfo(): PortInfo {
        val d = device
        val chip = when (javaClass.simpleName) {
            "Ch34xSerialDriver" -> "CH340"
            "FtdiSerialDriver" -> "FTDI"
            "Cp21xxSerialDriver" -> "CP210x"
            "CdcAcmSerialDriver" -> "CDC"
            "ProlificSerialDriver" -> "PL2303"
            else -> javaClass.simpleName.removeSuffix("SerialDriver")
        }
        val name = listOfNotNull(d.manufacturerName?.takeIf { it.isNotBlank() }, d.productName?.takeIf { it.isNotBlank() }).joinToString(" ")
        return PortInfo(d.deviceName, name.ifBlank { "USB %04X:%04X".format(d.vendorId, d.productId) }, chip)
    }

    fun driverFor(deviceName: String?): UsbSerialDriver? {
        val all = drivers()
        return all.firstOrNull { it.device.deviceName == deviceName } ?: all.firstOrNull()
    }

    private suspend fun ensurePermission(device: UsbDevice): Boolean {
        if (manager.hasPermission(device)) return true
        val action = context.packageName + ".USB_PERMISSION"
        val res = withTimeoutOrNull(60_000) {
            suspendCancellableCoroutine<Boolean> { cont ->
                val receiver = object : BroadcastReceiver() {
                    override fun onReceive(c: Context, i: Intent) {
                        runCatching { context.unregisterReceiver(this) }
                        if (cont.isActive) cont.resume(manager.hasPermission(device))
                    }
                }
                ContextCompat.registerReceiver(context, receiver, IntentFilter(action), ContextCompat.RECEIVER_NOT_EXPORTED)
                cont.invokeOnCancellation { runCatching { context.unregisterReceiver(receiver) } }
                val intent = Intent(action).setPackage(context.packageName)
                val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                val pi = PendingIntent.getBroadcast(context, 1, intent, flags)
                manager.requestPermission(device, pi)
            }
        }
        return res ?: manager.hasPermission(device)
    }

    sealed interface OpenResult {
        data class Ok(val port: UsbSerialPort, val info: PortInfo) : OpenResult
        data object NoDevice : OpenResult
        data object NoPermission : OpenResult
        data class Error(val message: String) : OpenResult
    }

    suspend fun open(deviceName: String?, baud: Int): OpenResult {
        val driver = driverFor(deviceName) ?: return OpenResult.NoDevice
        if (!ensurePermission(driver.device)) return OpenResult.NoPermission
        val conn = manager.openDevice(driver.device) ?: return OpenResult.Error("openDevice")
        val port = driver.ports.firstOrNull() ?: return OpenResult.Error("no port")
        return try {
            port.open(conn)
            port.setParameters(baud, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)
            OpenResult.Ok(port, driver.toInfo())
        } catch (e: Exception) {
            runCatching { port.close() }
            OpenResult.Error(e.message ?: e.javaClass.simpleName)
        }
    }
}
