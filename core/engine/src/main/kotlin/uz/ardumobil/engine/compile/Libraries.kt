package uz.ardumobil.engine.compile

import uz.ardumobil.engine.sketch.CodeCleaner
import java.io.File

/** Arduino kutubxonasi (1.0 yoki 1.5 formatda). */
data class Library(
    val name: String,
    val root: File,
    /** Sarlavhalar qidiriladigan papka (src/ yoki ildiz). */
    val includeDir: File,
    val sources: List<File>,
    val headers: Set<String>,
)

class LibraryIndex(dirs: List<File>) {
    val libraries: List<Library>
    private val byHeader = HashMap<String, Library>()

    init {
        val libs = ArrayList<Library>()
        // keyingi papkadagi bir xil nomli kutubxona oldingisini almashtiradi (foydalanuvchi > o'rnatilgan)
        val byName = LinkedHashMap<String, Library>()
        for (d in dirs) {
            val subs = d.listFiles()?.filter { it.isDirectory }?.sortedBy { it.name } ?: continue
            for (lib in subs) scan(lib)?.let { byName[it.name] = it }
        }
        libs.addAll(byName.values)
        libraries = libs
        for (l in libs) for (h in l.headers) byHeader.putIfAbsent(h, l)
    }

    private fun scan(dir: File): Library? {
        val src = File(dir, "src")
        return if (src.isDirectory) {
            val sources = src.walkTopDown().filter { it.isFile && isSource(it) && !isExample(it, src) }.sortedBy { it.path }.toList()
            val headers = src.listFiles()?.filter { it.isFile && isHeader(it) }?.map { it.name }?.toSet() ?: emptySet()
            if (headers.isEmpty()) null else Library(dir.name, dir, src, sources, headers)
        } else {
            val files = dir.listFiles()?.filter { it.isFile } ?: return null
            val util = File(dir, "utility")
            val sources = (files.filter { isSource(it) } +
                (util.listFiles()?.filter { it.isFile && isSource(it) } ?: emptyList())).sortedBy { it.path }
            val headers = files.filter { isHeader(it) }.map { it.name }.toSet()
            if (headers.isEmpty()) null else Library(dir.name, dir, dir, sources, headers)
        }
    }

    private fun isExample(f: File, base: File): Boolean =
        f.relativeTo(base).path.split(File.separatorChar).any { it == "examples" || it == "extras" }

    fun forHeader(h: String): Library? = byHeader[h.substringAfterLast('/')]?.takeIf {
        // "utility/x.h" kabi yo'llarni ham qabul qilamiz
        File(it.includeDir, h).isFile || File(it.includeDir, h.substringAfterLast('/')).isFile
    }

    /** Sketch matnidagi #include lardan kerakli kutubxonalarni (bog'liqliklari bilan) topadi. */
    fun resolve(sketchSources: List<String>, isCoreHeader: (String) -> Boolean): List<Library> {
        val result = LinkedHashMap<String, Library>()
        val queue = ArrayDeque<String>()
        for (s in sketchSources) queue.addAll(includesOf(s))
        val seenHeaders = HashSet<String>()
        while (queue.isNotEmpty()) {
            val h = queue.removeAt(0)
            if (!seenHeaders.add(h)) continue
            if (isCoreHeader(h)) continue
            val lib = forHeader(h) ?: continue
            if (result.containsKey(lib.name)) continue
            result[lib.name] = lib
            for (f in lib.sources + lib.includeDir.listFiles().orEmpty().filter { it.isFile && isHeader(it) }) {
                runCatching { queue.addAll(includesOf(f.readText())) }
            }
        }
        return result.values.toList()
    }

    companion object {
        private val includeRe = Regex("^[ \\t]*#[ \\t]*include[ \\t]*[<\"]([^>\"]+)[>\"]", RegexOption.MULTILINE)
        fun includesOf(text: String): List<String> = includeRe.findAll(CodeCleanerKeepIncludes.clean(text)).map { it.groupValues[1].trim() }.toList()
        fun isSource(f: File) = f.extension.lowercase() in setOf("c", "cpp", "s", "cc", "cxx")
        fun isHeader(f: File) = f.extension.lowercase() in setOf("h", "hpp", "hh")
    }
}

/** Izohlarni olib tashlaydi, lekin #include "..." dagi qo'shtirnoqni buzmaydi. */
internal object CodeCleanerKeepIncludes {
    fun clean(src: String): String {
        val lines = src.replace("\r\n", "\n").split('\n')
        val sb = StringBuilder()
        var inBlock = false
        for (l in lines) {
            var line = l
            if (inBlock) {
                val e = line.indexOf("*/")
                if (e < 0) { sb.append('\n'); continue }
                line = line.substring(e + 2); inBlock = false
            }
            val t = line.trimStart()
            if (t.startsWith("#")) {
                sb.append(line.substringBefore("//")).append('\n')
                continue
            }
            val cleaned = CodeCleaner.clean(line)
            val bs = cleaned.indexOf("/*")
            if (bs >= 0 && cleaned.indexOf("*/", bs + 2) < 0) inBlock = true
            sb.append(cleaned).append('\n')
        }
        return sb.toString()
    }
}
