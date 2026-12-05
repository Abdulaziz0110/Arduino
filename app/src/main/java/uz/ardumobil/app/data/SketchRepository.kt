package uz.ardumobil.app.data

import android.content.Context
import android.net.Uri
import java.io.File
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class SketchFile(val name: String, val text: String)

data class SketchInfo(val name: String, val modified: Long)

data class ExampleInfo(val category: String, val name: String)

class SketchRepository(private val context: Context) {

    val root: File get() = File(context.filesDir, "sketches").apply { mkdirs() }

    fun dir(name: String) = File(root, name)

    fun list(): List<SketchInfo> = root.listFiles()
        ?.filter { it.isDirectory && File(it, it.name + ".ino").isFile }
        ?.map { SketchInfo(it.name, File(it, it.name + ".ino").lastModified()) }
        ?.sortedByDescending { it.modified } ?: emptyList()

    fun exists(name: String) = File(dir(name), "$name.ino").isFile

    fun isValidName(name: String) = NAME_RE.matches(name)

    fun isValidFileName(name: String) = FILE_RE.matches(name)

    fun newName(): String {
        val d = LocalDate.now()
        val months = arrayOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
        val base = "sketch_" + months[d.monthValue - 1] + "%02d".format(d.dayOfMonth)
        for (c in 'a'..'z') if (!dir(base + c).exists()) return base + c
        var i = 1
        while (dir(base + "_" + i).exists()) i++
        return base + "_" + i
    }

    fun create(name: String = newName(), text: String = TEMPLATE): String {
        val d = dir(name)
        d.mkdirs()
        File(d, "$name.ino").writeText(text)
        return name
    }

    fun load(name: String): List<SketchFile> {
        val d = dir(name)
        val main = File(d, "$name.ino")
        val others = d.listFiles()?.filter { it.isFile && it != main && it.extension.lowercase() in EDITABLE }?.sortedBy { it.name } ?: emptyList()
        return (listOf(main) + others).filter { it.isFile }.map { SketchFile(it.name, it.readText()) }
    }

    fun save(name: String, files: List<SketchFile>) {
        val d = dir(name)
        d.mkdirs()
        for (f in files) {
            val target = File(d, f.name)
            val tmp = File(d, f.name + ".tmp")
            tmp.writeText(f.text)
            if (!tmp.renameTo(target)) { target.writeText(f.text); tmp.delete() }
        }
    }

    fun deleteFile(name: String, fileName: String) { File(dir(name), fileName).delete() }

    fun rename(old: String, new: String): Boolean {
        if (!isValidName(new) || dir(new).exists()) return false
        val od = dir(old)
        val nd = dir(new)
        if (!od.renameTo(nd)) return false
        File(nd, "$old.ino").renameTo(File(nd, "$new.ino"))
        return true
    }

    fun delete(name: String) { dir(name).deleteRecursively() }

    fun importIno(uri: Uri, displayName: String?): String {
        val text = context.contentResolver.openInputStream(uri)?.use { it.bufferedReader().readText() }
            ?: throw IllegalStateException("open")
        var base = (displayName ?: "imported").substringBeforeLast('.').replace(Regex("[^A-Za-z0-9_]"), "_")
        if (base.isEmpty() || !base[0].isLetterOrDigit()) base = "s_$base"
        var name = base.take(60)
        var i = 1
        while (dir(name).exists()) name = base.take(56) + "_" + i++
        return create(name, text)
    }

    /** Bitta fayl bo'lsa .ino, bir nechta bo'lsa .zip yozadi. */
    fun export(name: String, uri: Uri) {
        val files = load(name)
        context.contentResolver.openOutputStream(uri, "wt")?.use { os ->
            if (files.size == 1) {
                os.write(files[0].text.toByteArray())
            } else {
                ZipOutputStream(os).use { z ->
                    for (f in files) {
                        z.putNextEntry(ZipEntry("$name/${f.name}"))
                        z.write(f.text.toByteArray())
                        z.closeEntry()
                    }
                }
            }
        } ?: throw IllegalStateException("write")
    }

    fun isMultiFile(name: String) = load(name).size > 1

    // ---- misollar (assets/examples/<Bo'lim>/<Nom>/<Nom>.ino) ----
    fun examples(): List<ExampleInfo> {
        val am = context.assets
        val res = ArrayList<ExampleInfo>()
        for (cat in am.list("examples").orEmpty().sorted()) {
            for (ex in am.list("examples/$cat").orEmpty().sorted()) res += ExampleInfo(cat, ex)
        }
        return res
    }

    fun openExample(ex: ExampleInfo): String {
        val am = context.assets
        var name = ex.name
        var i = 1
        while (dir(name).exists()) name = ex.name + "_" + i++
        val d = dir(name).apply { mkdirs() }
        for (f in am.list("examples/${ex.category}/${ex.name}").orEmpty()) {
            val target = if (f == ex.name + ".ino") "$name.ino" else f
            am.open("examples/${ex.category}/${ex.name}/$f").use { input -> File(d, target).outputStream().use { input.copyTo(it) } }
        }
        return name
    }

    companion object {
        val NAME_RE = Regex("^[A-Za-z0-9_][A-Za-z0-9_.-]{0,62}$")
        val FILE_RE = Regex("^[A-Za-z0-9_][A-Za-z0-9_.-]{0,62}\\.(ino|h|hpp|c|cpp)$")
        val EDITABLE = setOf("ino", "h", "hpp", "c", "cpp", "s")
        const val TEMPLATE = "void setup() {\n  // bir marta ishlaydigan kod\n\n}\n\nvoid loop() {\n  // takrorlanadigan kod\n\n}\n"
    }
}
