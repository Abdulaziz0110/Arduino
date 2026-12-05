package uz.ardumobil.app.data

import android.content.Context
import android.net.Uri
import uz.ardumobil.engine.compile.LibraryIndex
import java.io.File

data class LibInfo(val name: String, val builtIn: Boolean, val headers: List<String>)

class LibraryRepository(private val context: Context, private val arduinoDir: () -> File) {
    val userDir: File get() = File(context.filesDir, "libraries").apply { mkdirs() }
    val builtInDir: File get() = File(arduinoDir(), "libraries")

    fun index() = LibraryIndex(listOf(builtInDir, userDir))

    fun list(): List<LibInfo> {
        val idx = index()
        val user = userDir.listFiles()?.map { it.name }?.toSet() ?: emptySet()
        return idx.libraries.map { LibInfo(it.name, it.name !in user, it.headers.sorted()) }.sortedBy { it.name.lowercase() }
    }

    sealed interface ImportResult {
        data class Ok(val name: String) : ImportResult
        data object NoHeaders : ImportResult
        data class Error(val message: String) : ImportResult
    }

    /** GitHub'dan yuklangan kutubxona zip'ini o'rnatadi. */
    fun importZip(uri: Uri): ImportResult = try {
        val cr = context.contentResolver
        val root = cr.openInputStream(uri)?.use { ZipUtil.commonRoot(it) }
        val tmp = File(context.cacheDir, "libimport").apply { deleteRecursively(); mkdirs() }
        cr.openInputStream(uri)?.use { ZipUtil.unzip(it, tmp, stripRoot = root != null) } ?: throw IllegalStateException("open")
        var name = (root ?: "library").removeSuffix("-master").removeSuffix("-main").replace(Regex("[^A-Za-z0-9_.-]"), "_")
        Regex("^name=(.+)$", RegexOption.MULTILINE).find(File(tmp, "library.properties").takeIf { it.isFile }?.readText() ?: "")
            ?.let { name = it.groupValues[1].trim().replace(Regex("[^A-Za-z0-9_.-]"), "_") }
        val hasHeader = File(tmp, "src").walkTopDown().any { LibraryIndex.isHeader(it) } ||
            tmp.listFiles()?.any { it.isFile && LibraryIndex.isHeader(it) } == true
        if (!hasHeader) {
            tmp.deleteRecursively(); ImportResult.NoHeaders
        } else {
            val dst = File(userDir, name)
            dst.deleteRecursively()
            if (!tmp.renameTo(dst)) { tmp.copyRecursively(dst, overwrite = true); tmp.deleteRecursively() }
            ImportResult.Ok(name)
        }
    } catch (e: Exception) {
        ImportResult.Error(e.message ?: e.javaClass.simpleName)
    }

    fun delete(name: String) = File(userDir, name).deleteRecursively()
}
