package uz.ardumobil.engine.upload

/** Intel HEX -> xotira tasviri. */
class FlashImage(val data: ByteArray, val start: Int, val end: Int) {
    val size get() = end - start
}

object IntelHex {
    class HexException(msg: String) : Exception(msg)

    fun parse(text: String, fill: Byte = 0xFF.toByte()): FlashImage {
        val bytes = HashMap<Int, Byte>()
        var base = 0
        var minA = Int.MAX_VALUE
        var maxA = -1
        var eof = false
        for ((ln, raw) in text.lineSequence().withIndex()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            if (!line.startsWith(":")) throw HexException("Qator ${ln + 1}: ':' bilan boshlanmagan")
            val b = hexToBytes(line.substring(1), ln + 1)
            if (b.size < 5) throw HexException("Qator ${ln + 1}: juda qisqa")
            val count = b[0].toInt() and 0xFF
            if (b.size != count + 5) throw HexException("Qator ${ln + 1}: uzunlik mos emas")
            var sum = 0
            for (x in b) sum += x.toInt() and 0xFF
            if (sum and 0xFF != 0) throw HexException("Qator ${ln + 1}: nazorat yig'indisi xato")
            val addr = ((b[1].toInt() and 0xFF) shl 8) or (b[2].toInt() and 0xFF)
            when (b[3].toInt() and 0xFF) {
                0x00 -> for (i in 0 until count) {
                    val a = base + addr + i
                    bytes[a] = b[4 + i]
                    if (a < minA) minA = a
                    if (a > maxA) maxA = a
                }
                0x01 -> { eof = true }
                0x02 -> base = (((b[4].toInt() and 0xFF) shl 8) or (b[5].toInt() and 0xFF)) shl 4
                0x04 -> base = (((b[4].toInt() and 0xFF) shl 8) or (b[5].toInt() and 0xFF)) shl 16
                0x03, 0x05 -> {}
                else -> throw HexException("Qator ${ln + 1}: noma'lum yozuv turi")
            }
            if (eof) break
        }
        if (maxA < 0) throw HexException("HEX faylda ma'lumot yo'q")
        val start = 0
        val end = maxA + 1
        val data = ByteArray(end) { fill }
        for ((a, v) in bytes) data[a] = v
        return FlashImage(data, start, end)
    }

    private fun hexToBytes(s: String, ln: Int): ByteArray {
        if (s.length % 2 != 0) throw HexException("Qator $ln: toq uzunlik")
        return ByteArray(s.length / 2) { i ->
            val hi = Character.digit(s[i * 2], 16)
            val lo = Character.digit(s[i * 2 + 1], 16)
            if (hi < 0 || lo < 0) throw HexException("Qator $ln: noto'g'ri belgi")
            ((hi shl 4) or lo).toByte()
        }
    }
}
