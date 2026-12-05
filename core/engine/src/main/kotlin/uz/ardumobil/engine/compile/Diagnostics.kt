package uz.ardumobil.engine.compile

enum class Severity { ERROR, WARNING, NOTE }

data class Diagnostic(
    /** Fayl nomi (faqat nomi, yo'lsiz) yoki null */
    val file: String?,
    val line: Int,
    val column: Int,
    val severity: Severity,
    val message: String,
    /** O'zbekcha qisqa maslahat (bo'lsa) */
    val hint: String? = null,
)

object DiagnosticParser {
    private val re = Regex("^(.*?):(\\d+):(?:(\\d+):)?\\s*(fatal error|error|warning|note):\\s*(.*)$")
    private val undefinedRef = Regex("undefined reference to `([^']+)'")

    fun parse(output: String): List<Diagnostic> {
        val list = ArrayList<Diagnostic>()
        for (raw in output.lineSequence()) {
            val line = raw.trimEnd()
            val m = re.find(line)
            if (m != null) {
                val sev = when (m.groupValues[4]) {
                    "warning" -> Severity.WARNING
                    "note" -> Severity.NOTE
                    else -> Severity.ERROR
                }
                val file = m.groupValues[1].substringAfterLast('/').substringAfterLast('\\')
                val msg = m.groupValues[5]
                list += Diagnostic(file, m.groupValues[2].toInt(), m.groupValues[3].toIntOrNull() ?: 0, sev, msg, hintFor(msg))
                continue
            }
            undefinedRef.find(line)?.let {
                val name = it.groupValues[1]
                list += Diagnostic(null, 0, 0, Severity.ERROR, "undefined reference to `$name'",
                    "'$name' e'lon qilingan, lekin uning tanasi (kodi) yo'q yoki kerakli kutubxona ulanmagan")
            }
        }
        return list
    }

    fun hintFor(msg: String): String? = when {
        msg.contains("No such file or directory") && msg.contains(".h") ->
            "Bu kutubxona o'rnatilmagan yoki nomi xato yozilgan"
        msg.contains("was not declared in this scope") ->
            "Bu nom e'lon qilinmagan: harf xatosini tekshiring yoki e'lonini yuqoriga ko'chiring"
        msg.contains("expected ';'") -> "Oldingi qator oxirida ; (nuqta-vergul) qolib ketgan"
        msg.contains("expected '}'") || msg.contains("expected declaration before '}'") ->
            "Qavslar { } soni mos emas"
        msg.contains("redefinition of") -> "Bu nom ikki marta e'lon qilingan"
        msg.contains("does not name a type") -> "Tur nomi noto'g'ri yoki kutubxona ulanmagan"
        msg.contains("too few arguments") -> "Funksiyaga kamroq qiymat berilgan"
        msg.contains("too many arguments") -> "Funksiyaga ortiqcha qiymat berilgan"
        msg.contains("stray") -> "Kodda noto'g'ri belgi bor (masalan, ruscha yoki chiroyli qo'shtirnoq)"
        else -> null
    }
}
