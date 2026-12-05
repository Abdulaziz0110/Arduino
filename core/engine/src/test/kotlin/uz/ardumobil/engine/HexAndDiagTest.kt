package uz.ardumobil.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uz.ardumobil.engine.compile.DiagnosticParser
import uz.ardumobil.engine.compile.Severity
import uz.ardumobil.engine.compile.SizeParser
import uz.ardumobil.engine.upload.IntelHex

class HexAndDiagTest {
    @Test fun parsesHex() {
        val hex = ":100000000C9434000C943E000C943E000C943E0082\n:00000001FF\n"
        val img = IntelHex.parse(hex)
        assertEquals(16, img.end)
        assertEquals(0x0C.toByte(), img.data[0])
        assertEquals(0x94.toByte(), img.data[1])
    }

    @Test(expected = IntelHex.HexException::class)
    fun badChecksum() { IntelHex.parse(":100000000C9434000C943E000C943E000C943E0083\n") }

    @Test fun parsesGccErrors() {
        val out = """
            Seyf.ino: In function 'void loop()':
            Seyf.ino:12:5: error: 'foo' was not declared in this scope
            /data/x/core/wiring.c:3:1: warning: something
            sketch.ino.cpp.o: In function `loop':
            Seyf.ino:20: undefined reference to `bar()'
        """.trimIndent()
        val d = DiagnosticParser.parse(out)
        assertEquals("Seyf.ino", d[0].file)
        assertEquals(12, d[0].line)
        assertEquals(5, d[0].column)
        assertEquals(Severity.ERROR, d[0].severity)
        assertNotNull(d[0].hint)
        assertEquals("wiring.c", d[1].file)
        assertEquals(Severity.WARNING, d[1].severity)
        assertTrue(d.any { it.message.contains("bar()") })
    }

    @Test fun parsesSize() {
        val out = "x.elf  :\nsection   size      addr\n.data       34   8388864\n.text     1234         0\n.bss       200   8388898\nTotal     1468\n"
        assertEquals(1268 to 234, SizeParser.parse(out))
    }
}
