package uz.ardumobil.app.usb

import com.hoho.android.usbserial.driver.UsbSerialPort
import uz.ardumobil.engine.upload.SerialLink

/** engine'dagi STK500 yuklagich uchun USB port. */
class UsbSerialLink(private val port: UsbSerialPort) : SerialLink {
    private val scratch = ByteArray(256)

    override fun write(data: ByteArray) {
        port.write(data, 2000)
    }

    private val pending = ArrayDeque<Byte>()

    override fun read(buf: ByteArray, timeoutMs: Int): Int {
        if (pending.isEmpty()) {
            // ba'zi drayverlar kichik buferni yoqtirmaydi - har doim 256 bayt bilan o'qiymiz
            val n = port.read(scratch, timeoutMs.coerceAtLeast(1))
            for (i in 0 until n) pending.addLast(scratch[i])
        }
        val c = minOf(pending.size, buf.size)
        for (i in 0 until c) buf[i] = pending.removeAt(0)
        return c
    }

    override fun setDtrRts(on: Boolean) {
        runCatching { port.setDTR(on) }
        runCatching { port.setRTS(on) }
    }

    override fun drain() {
        pending.clear()
        runCatching { port.purgeHwBuffers(true, false) }
        repeat(20) {
            val n = runCatching { port.read(scratch, 15) }.getOrDefault(0)
            if (n <= 0) return
        }
    }
}
