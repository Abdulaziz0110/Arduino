package uz.ardumobil.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import uz.ardumobil.app.data.ZipUtil
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ZipUtilTest {
    private fun zipOf(vararg entries: Pair<String, String>): ByteArray {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { z -> for ((n, t) in entries) { z.putNextEntry(ZipEntry(n)); z.write(t.toByteArray()); z.closeEntry() } }
        return bos.toByteArray()
    }

    @Test fun unzipsWithStripRoot() {
        val data = zipOf("Lib-master/src/Lib.h" to "x", "Lib-master/library.properties" to "name=Lib")
        assertEquals("Lib-master", ZipUtil.commonRoot(ByteArrayInputStream(data)))
        val dir = Files.createTempDirectory("z").toFile()
        val n = ZipUtil.unzip(ByteArrayInputStream(data), dir, stripRoot = true)
        assertEquals(2, n)
        assertTrue(File(dir, "src/Lib.h").isFile)
    }

    @Test(expected = IOException::class)
    fun rejectsZipSlip() {
        val dir = Files.createTempDirectory("z").toFile()
        ZipUtil.unzip(ByteArrayInputStream(zipOf("../evil.txt" to "x")), dir)
    }

    @Test fun noCommonRootForFlatZip() {
        assertEquals(null, ZipUtil.commonRoot(ByteArrayInputStream(zipOf("a.h" to "1", "b/c.h" to "2"))))
    }
}
