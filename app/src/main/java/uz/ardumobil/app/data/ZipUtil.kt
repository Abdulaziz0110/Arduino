package uz.ardumobil.app.data

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipInputStream

object ZipUtil {
    /**
     * Zip oqimini papkaga ochadi. Zip-slip (../) himoyasi bor.
     * @param stripRoot zip ichidagi yagona yuqori papkani olib tashlash
     */
    fun unzip(input: InputStream, dest: File, stripRoot: Boolean = false, onEntry: (String) -> Unit = {}): Int {
        dest.mkdirs()
        val canonicalDest = dest.canonicalPath + File.separator
        var count = 0
        ZipInputStream(input.buffered()).use { zis ->
            while (true) {
                val e = zis.nextEntry ?: break
                var name = e.name.replace('\\', '/')
                if (stripRoot) {
                    val idx = name.indexOf('/')
                    name = if (idx >= 0) name.substring(idx + 1) else ""
                }
                if (name.isEmpty() || name.startsWith("__MACOSX")) { zis.closeEntry(); continue }
                val out = File(dest, name)
                if (!out.canonicalPath.startsWith(canonicalDest) && out.canonicalPath + File.separator != canonicalDest) {
                    throw IOException("Zip ichida xavfli yo'l: ${e.name}")
                }
                if (e.isDirectory) {
                    out.mkdirs()
                } else {
                    out.parentFile?.mkdirs()
                    out.outputStream().use { zis.copyTo(it) }
                    count++
                    onEntry(name)
                }
                zis.closeEntry()
            }
        }
        return count
    }

    /** Zip ichidagi barcha yo'llar bitta umumiy papkada bo'lsa, uning nomini qaytaradi. */
    fun commonRoot(input: InputStream): String? {
        var root: String? = null
        ZipInputStream(input.buffered()).use { zis ->
            while (true) {
                val e = zis.nextEntry ?: break
                val n = e.name.replace('\\', '/')
                if (n.startsWith("__MACOSX")) continue
                val first = n.substringBefore('/')
                if (!n.contains('/')) return null
                if (root == null) root = first else if (root != first) return null
            }
        }
        return root
    }
}
