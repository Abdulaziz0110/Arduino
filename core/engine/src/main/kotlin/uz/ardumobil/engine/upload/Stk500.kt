package uz.ardumobil.engine.upload

/** USB-serial ulanish (Android'da usb-serial-for-android, testda emulyator). */
interface SerialLink {
    fun write(data: ByteArray)
    /** timeoutMs ichida o'qilgan baytlar soni (0 = hech narsa kelmadi). */
    fun read(buf: ByteArray, timeoutMs: Int): Int
    fun setDtrRts(on: Boolean)
    /** Kirish buferini tozalash. */
    fun drain()
    fun sleep(ms: Long) { Thread.sleep(ms) }
}

class UploadException(msg: String) : Exception(msg)

fun interface UploadProgress {
    fun onProgress(stage: String, fraction: Float)
}

/**
 * STK500v1 (Arduino bootloader: optiboot va eski ATmegaBOOT).
 * avrdude -c arduino bilan bir xil ketma-ketlik.
 */
class Stk500Uploader(private val link: SerialLink) {

    fun upload(image: FlashImage, pageSize: Int, signature: ByteArray?, verify: Boolean = true, progress: UploadProgress = UploadProgress { _, _ -> }) {
        progress.onProgress("Plata qayta yuklanmoqda (reset)", 0f)
        resetBoard()
        progress.onProgress("Bootloader bilan bog'lanilmoqda", 0f)
        sync()
        if (signature != null) {
            val sig = command(byteArrayOf(STK_READ_SIGN), 3)
            if (!sig.contentEquals(signature)) {
                throw UploadException("Mikrokontroller imzosi mos emas: ${sig.hex()} (kutilgan ${signature.hex()}). Plata turini tekshiring.")
            }
        }
        command(byteArrayOf(STK_ENTER_PROGMODE), 0)

        val len = ((image.end + pageSize - 1) / pageSize) * pageSize
        val data = ByteArray(len) { if (it < image.data.size) image.data[it] else 0xFF.toByte() }
        val pages = len / pageSize
        for (p in 0 until pages) {
            val addr = p * pageSize
            loadAddress(addr)
            val cmd = ByteArray(4 + pageSize)
            cmd[0] = STK_PROG_PAGE
            cmd[1] = (pageSize shr 8).toByte()
            cmd[2] = (pageSize and 0xFF).toByte()
            cmd[3] = 'F'.code.toByte()
            System.arraycopy(data, addr, cmd, 4, pageSize)
            command(cmd, 0, timeoutMs = 1000)
            progress.onProgress("Yozilmoqda", (p + 1).toFloat() / pages * (if (verify) 0.5f else 1f))
        }
        if (verify) {
            for (p in 0 until pages) {
                val addr = p * pageSize
                loadAddress(addr)
                val back = command(byteArrayOf(STK_READ_PAGE, (pageSize shr 8).toByte(), (pageSize and 0xFF).toByte(), 'F'.code.toByte()), pageSize, timeoutMs = 1000)
                for (i in 0 until pageSize) {
                    if (back[i] != data[addr + i]) {
                        throw UploadException("Tekshirishda xato: 0x%04X manzilda %02X o'rniga %02X".format(addr + i, data[addr + i], back[i]))
                    }
                }
                progress.onProgress("Tekshirilmoqda", 0.5f + (p + 1).toFloat() / pages * 0.5f)
            }
        }
        command(byteArrayOf(STK_LEAVE_PROGMODE), 0)
        progress.onProgress("Tayyor", 1f)
    }

    private fun resetBoard() {
        link.setDtrRts(false)
        link.sleep(250)
        link.setDtrRts(true)
        link.sleep(50)
        drainAll()
    }

    private fun sync() {
        val buf = ByteArray(2)
        for (attempt in 0 until 10) {
            drainAll()
            link.write(byteArrayOf(STK_GET_SYNC, CRC_EOP))
            val n = readExact(buf, 2, 300)
            if (n == 2 && buf[0] == STK_INSYNC && buf[1] == STK_OK) {
                settle()
                return
            }
            if (attempt == 4) {
                // ikkinchi urinish: yana reset
                resetBoard()
            }
        }
        throw UploadException(
            "Plata javob bermadi (sync xatosi).\n" +
                "• Plata turi to'g'rimi? Eski Nano uchun \"Old Bootloader\" ni tanlang.\n" +
                "• USB sim ma'lumot uzatadimi (faqat zaryad emasmi)?\n" +
                "• Serial monitor yopiqmi?"
        )
    }

    /**
     * Oldingi GET_SYNC larga kechikib kelgan javoblar (14 10 14 10 ...) keyingi buyruq javobiga
     * aralashib ketmasligi uchun: biroz kutib tozalaymiz va "toza" sinxronni tasdiqlaymiz.
     * (Eski Nano bootloaderi yoqilish paytida bir nechta so'rovga birdan javob beradi.)
     */
    private fun settle() {
        val buf = ByteArray(2)
        val extra = ByteArray(1)
        for (i in 0 until 4) {
            link.sleep(80)
            drainAll()
            link.write(byteArrayOf(STK_GET_SYNC, CRC_EOP))
            val n = readExact(buf, 2, 400)
            if (n == 2 && buf[0] == STK_INSYNC && buf[1] == STK_OK) {
                // javobdan keyin ortiqcha bayt kelmasa - bufer toza
                if (readExact(extra, 1, 60) == 0) return
            }
        }
        link.sleep(80)
        drainAll()
    }

    private fun loadAddress(byteAddr: Int) {
        val w = byteAddr / 2
        command(byteArrayOf(STK_LOAD_ADDRESS, (w and 0xFF).toByte(), ((w shr 8) and 0xFF).toByte()), 0)
    }

    /** buyruq + CRC_EOP yuboradi, INSYNC + [answerLen bayt] + OK kutadi. */
    private fun command(body: ByteArray, answerLen: Int, timeoutMs: Int = 500): ByteArray {
        val pkt = ByteArray(body.size + 1)
        System.arraycopy(body, 0, pkt, 0, body.size)
        pkt[body.size] = CRC_EOP
        link.write(pkt)
        val head = ByteArray(1)
        if (readExact(head, 1, timeoutMs) != 1) throw UploadException("Plata javob bermadi (buyruq 0x%02X)".format(body[0]))
        // oldingi sinxron so'rovlardan qolgan yolg'iz OK baytlarni o'tkazib yuboramiz
        var skipped = 0
        while (head[0] == STK_OK && skipped < 8) {
            if (readExact(head, 1, timeoutMs) != 1) throw UploadException("Plata javob bermadi (buyruq 0x%02X)".format(body[0]))
            skipped++
        }
        if (head[0] != STK_INSYNC) throw UploadException("Plata bilan sinxron yo'qoldi (0x%02X, buyruq 0x%02X)".format(head[0], body[0]))
        val ans = ByteArray(answerLen)
        if (answerLen > 0 && readExact(ans, answerLen, timeoutMs) != answerLen) throw UploadException("Javob to'liq kelmadi")
        val tail = ByteArray(1)
        if (readExact(tail, 1, timeoutMs) != 1 || tail[0] != STK_OK) throw UploadException("Plata buyruqni qabul qilmadi (0x%02X)".format(body[0]))
        return ans
    }

    /** Ortiqcha kelgan baytlar yo'qolmasligi uchun ichki bufer. */
    private val rx = ArrayDeque<Byte>()
    private val tmp = ByteArray(256)

    private fun drainAll() { rx.clear(); link.drain() }

    private fun readExact(buf: ByteArray, n: Int, timeoutMs: Int): Int {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (rx.size < n) {
            val left = (deadline - System.currentTimeMillis()).toInt()
            if (left <= 0) break
            val r = link.read(tmp, left)
            for (i in 0 until r) rx.addLast(tmp[i])
        }
        val got = minOf(n, rx.size)
        for (i in 0 until got) buf[i] = rx.removeAt(0)
        return got
    }

    private fun ByteArray.hex() = joinToString(" ") { "%02X".format(it) }

    companion object {
        const val STK_OK: Byte = 0x10
        const val STK_INSYNC: Byte = 0x14
        const val CRC_EOP: Byte = 0x20
        const val STK_GET_SYNC: Byte = 0x30
        const val STK_ENTER_PROGMODE: Byte = 0x50
        const val STK_LEAVE_PROGMODE: Byte = 0x51
        const val STK_LOAD_ADDRESS: Byte = 0x55
        const val STK_PROG_PAGE: Byte = 0x64
        const val STK_READ_PAGE: Byte = 0x74
        const val STK_READ_SIGN: Byte = 0x75
    }
}
