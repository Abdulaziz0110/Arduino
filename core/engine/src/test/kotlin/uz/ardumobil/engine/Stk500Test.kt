package uz.ardumobil.engine

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import uz.ardumobil.engine.upload.FlashImage
import uz.ardumobil.engine.upload.SerialLink
import uz.ardumobil.engine.upload.Stk500Uploader
import uz.ardumobil.engine.upload.UploadException

/** optiboot / ATmegaBOOT xatti-harakatini taqlid qiluvchi soxta bootloader. */
class FakeBootloader(
    private val alive: Boolean = true,
    private val sig: ByteArray = byteArrayOf(0x1E, 0x95.toByte(), 0x0F),
    /** birinchi N ta GET_SYNC ga javob kechikadi va keyingisi bilan birga keladi (eski Nano) */
    private val deferredSyncs: Int = 0,
) : SerialLink {
    private var syncCount = 0
    private var deferred = 0
    private var lateAfterReads = 0
    val flash = ByteArray(32768) { 0xFF.toByte() }
    private val out = ArrayDeque<Byte>()
    private val inBuf = ArrayList<Byte>()
    private var addr = 0
    var resets = 0
    var chunky = true   // javoblarni bo'lib-bo'lib yuborish

    override fun write(data: ByteArray) {
        if (!alive) return
        lateEcho()
        for (b in data) inBuf.add(b)
        process()
    }

    private fun need(n: Int) = inBuf.size >= n
    private fun reply(vararg b: Byte) { out.add(0x14); b.forEach { out.add(it) }; out.add(0x10) }

    private fun process() {
        while (inBuf.isNotEmpty()) {
            val c = inBuf[0].toInt() and 0xFF
            val len = when (c) {
                0x30, 0x50, 0x51, 0x75 -> 2
                0x55 -> 4
                0x64, 0x74 -> { if (!need(4)) return; val n = ((inBuf[1].toInt() and 0xFF) shl 8) or (inBuf[2].toInt() and 0xFF); if (c == 0x64) 5 + n else 5 }
                else -> { inBuf.removeAt(0); continue }
            }
            if (!need(len)) return
            val pkt = ByteArray(len) { inBuf[it] }
            repeat(len) { inBuf.removeAt(0) }
            if (pkt.last() != 0x20.toByte()) { out.add(0x15); continue }
            when (c) {
                0x30 -> {
                    syncCount++
                    if (syncCount <= deferredSyncs) deferred++
                    else { repeat(deferred) { reply() }; if (deferred > 0) lateAfterReads = 1; deferred = 0; reply() }
                }
                0x50, 0x51 -> reply()
                0x75 -> reply(*sig)
                0x55 -> { addr = (((pkt[1].toInt() and 0xFF) or ((pkt[2].toInt() and 0xFF) shl 8))) * 2; reply() }
                0x64 -> { val n = len - 5; for (i in 0 until n) flash[addr + i] = pkt[4 + i]; reply() }
                0x74 -> { val n = ((pkt[1].toInt() and 0xFF) shl 8) or (pkt[2].toInt() and 0xFF); reply(*flash.copyOfRange(addr, addr + n)) }
            }
        }
    }

    override fun read(buf: ByteArray, timeoutMs: Int): Int {
        if (out.isEmpty()) { Thread.sleep(minOf(timeoutMs, 5).toLong()); return 0 }
        val n = if (chunky) minOf(out.size, 3, buf.size) else minOf(out.size, buf.size)
        for (i in 0 until n) buf[i] = out.removeAt(0)
        return n
    }
    override fun setDtrRts(on: Boolean) { if (on) resets++ }
    override fun drain() { out.clear() }
    /** kechikkan javob drain'dan keyin, keyingi buyruq javobidan oldin keladi */
    private fun lateEcho() { if (lateAfterReads > 0) { lateAfterReads--; out.add(0x14); out.add(0x10) } }
    override fun sleep(ms: Long) {}
}

class Stk500Test {
    @Test fun uploadsAndVerifies() {
        val data = ByteArray(1000) { (it * 7).toByte() }
        val bl = FakeBootloader()
        Stk500Uploader(bl).upload(FlashImage(data, 0, data.size), 128, byteArrayOf(0x1E, 0x95.toByte(), 0x0F))
        assertArrayEquals(data, bl.flash.copyOfRange(0, data.size))
        assertTrue(bl.flash[1000] == 0xFF.toByte())
    }

    @Test fun oldBootloaderLateSyncReplies() {
        val data = ByteArray(700) { (it * 3).toByte() }
        val bl = FakeBootloader(deferredSyncs = 3)
        Stk500Uploader(bl).upload(FlashImage(data, 0, data.size), 128, byteArrayOf(0x1E, 0x95.toByte(), 0x0F))
        assertArrayEquals(data, bl.flash.copyOfRange(0, data.size))
    }

    @Test fun noBoardGivesClearError() {
        try {
            Stk500Uploader(FakeBootloader(alive = false)).upload(FlashImage(ByteArray(10), 0, 10), 128, null)
            fail("xato kutilgan edi")
        } catch (e: UploadException) {
            assertTrue(e.message.orEmpty().contains("Old Bootloader"))
        }
    }

    @Test fun wrongSignature() {
        try {
            Stk500Uploader(FakeBootloader(sig = byteArrayOf(0x1E, 0x98.toByte(), 0x01))).upload(FlashImage(ByteArray(10), 0, 10), 128, byteArrayOf(0x1E, 0x95.toByte(), 0x0F))
            fail()
        } catch (e: UploadException) { assertTrue(e.message.orEmpty().contains("imzosi")) }
    }
}
