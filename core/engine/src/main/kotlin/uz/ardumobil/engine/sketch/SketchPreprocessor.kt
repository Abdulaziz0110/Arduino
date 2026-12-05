package uz.ardumobil.engine.sketch

/**
 * Arduino .ino fayllarini bitta to'g'ri C++ faylga aylantiradi:
 *  - boshiga `#include <Arduino.h>` qo'shadi;
 *  - prototipi yo'q funksiyalar uchun prototip yozadi;
 *  - prototipni, u ishlatadigan struct/class/enum e'lon qilingandan KEYIN qo'yadi
 *    (Arduino IDE 1.8 dagi "'X' was not declared in this scope" xatosi bo'lmasligi uchun);
 *  - `#line` bilan xato qatorlari asl .ino fayl va qatoriga to'g'ri ko'rsatiladi.
 */
class SketchPreprocessor {

    data class InoFile(val name: String, val text: String)

    data class Result(val cpp: String, val prototypes: List<String>)

    fun process(files: List<InoFile>): Result {
        require(files.isNotEmpty()) { "Sketch bo'sh" }
        // 1) birlashtirish. Har fayl qatorlari uchun (fayl, qator) xaritasi.
        val lines = ArrayList<String>()
        val origin = ArrayList<Pair<String, Int>>()
        for (f in files) {
            val normalized = f.text.replace("\r\n", "\n").replace('\r', '\n')
            val fl = normalized.split('\n')
            for ((i, l) in fl.withIndex()) {
                lines.add(l)
                origin.add(f.name to (i + 1))
            }
        }
        val combined = lines.joinToString("\n")
        val lineStarts = IntArray(lines.size)
        run {
            var off = 0
            for (i in lines.indices) {
                lineStarts[i] = off
                off += lines[i].length + 1
            }
        }
        fun lineOf(offset: Int): Int {
            var lo = 0
            var hi = lineStarts.size - 1
            while (lo < hi) {
                val mid = (lo + hi + 1) / 2
                if (lineStarts[mid] <= offset) lo = mid else hi = mid - 1
            }
            return lo
        }

        // 2) tahlil
        val clean = CodeCleaner.clean(combined)
        val scan = TopLevelScanner(clean).scan()

        val existing = HashSet<String>()
        for (p in scan.prototypes) existing.add(p.key)

        val funcs = scan.functions.filter { it.key !in existing && !it.hasDefaultArgs }
        // bir xil funksiya ikki marta bo'lmasin
        val seen = HashSet<String>()
        val unique = funcs.filter { seen.add(it.key) }

        // 3) joylashtirish nuqtalari (qator indeksi bo'yicha)
        val inserts = sortedMapOf<Int, MutableList<String>>()
        if (unique.isNotEmpty()) {
            val firstFunc = scan.functions.minOf { it.headerStart }
            val baseLine = lineOf(firstFunc)
            for (fn in unique) {
                var lineIdx = baseLine
                val ids = identifierRegex.findAll(fn.signatureText).map { it.value }.toSet()
                for (t in scan.types) {
                    if (t.name in ids && t.end <= fn.headerStart) {
                        val after = lineOf(t.end) + 1
                        if (after > lineIdx) lineIdx = after
                    }
                }
                // o'z ta'rifidan keyin qo'yib bo'lmaydi
                val own = lineOf(fn.headerStart)
                if (lineIdx > own) lineIdx = own
                inserts.getOrPut(lineIdx) { mutableListOf() }.add(fn.prototype)
            }
        }

        // 4) natija
        val sb = StringBuilder()
        sb.append("#include <Arduino.h>\n")
        var currentFile: String? = null
        for (i in lines.indices) {
            val (file, ln) = origin[i]
            val protos = inserts[i]
            if (protos != null) {
                for (p in protos) sb.append(p).append('\n')
                currentFile = null
            }
            if (file != currentFile || protos != null || (i > 0 && origin[i - 1].second + 1 != ln)) {
                sb.append("#line ").append(ln).append(" \"").append(file).append("\"\n")
                currentFile = file
            }
            sb.append(lines[i]).append('\n')
        }
        return Result(sb.toString(), unique.map { it.prototype })
    }

    companion object {
        private val identifierRegex = Regex("[A-Za-z_][A-Za-z0-9_]*")
    }
}

/** Izoh, satr va belgi literallarini bo'sh joy bilan almashtiradi (uzunlik va qatorlar saqlanadi). */
object CodeCleaner {
    fun clean(src: String): String {
        val out = CharArray(src.length)
        var i = 0
        val n = src.length
        while (i < n) {
            val c = src[i]
            if (c == '/' && i + 1 < n && src[i + 1] == '/') {
                while (i < n && src[i] != '\n') { out[i] = ' '; i++ }
            } else if (c == '/' && i + 1 < n && src[i + 1] == '*') {
                out[i] = ' '; out[i + 1] = ' '; i += 2
                while (i < n && !(src[i] == '*' && i + 1 < n && src[i + 1] == '/')) {
                    out[i] = if (src[i] == '\n') '\n' else ' '; i++
                }
                if (i < n) { out[i] = ' '; i++ }
                if (i < n) { out[i] = ' '; i++ }
            } else if (c == '"' || c == '\'') {
                // R"(...)" xom satrlarni ham oddiy satr sifatida qaraymiz
                out[i] = c; i++
                while (i < n && src[i] != c && src[i] != '\n') {
                    if (src[i] == '\\' && i + 1 < n) { out[i] = ' '; i++ }
                    out[i] = ' '; i++
                }
                if (i < n) { out[i] = src[i]; i++ }
            } else {
                out[i] = c; i++
            }
        }
        return String(out)
    }
}

internal class TopLevelScanner(private val s: String) {

    data class Func(
        val name: String,
        val headerStart: Int,
        val prototype: String,
        val signatureText: String,
        val key: String,
        val hasDefaultArgs: Boolean,
    )

    data class TypeDecl(val name: String, val start: Int, val end: Int)

    data class Scan(val functions: List<Func>, val prototypes: List<Func>, val types: List<TypeDecl>)

    private val functions = ArrayList<Func>()
    private val prototypes = ArrayList<Func>()
    private val types = ArrayList<TypeDecl>()

    fun scan(): Scan {
        var i = 0
        val n = s.length
        var stmtStart = 0       // joriy yuqori darajadagi gapning boshi
        var depth = 0
        var lineStart = true
        while (i < n) {
            val c = s[i]
            if (lineStart && depth == 0) {
                // preprotsessor qatori: butunlay o'tkazib yuboramiz (\ bilan davom etishi mumkin)
                var j = i
                while (j < n && (s[j] == ' ' || s[j] == '\t')) j++
                if (j < n && s[j] == '#') {
                    while (j < n && s[j] != '\n') {
                        if (s[j] == '\\' && j + 1 < n && s[j + 1] == '\n') j++
                        j++
                    }
                    i = j
                    stmtStart = i + 1
                    lineStart = true
                    i++
                    continue
                }
            }
            lineStart = c == '\n'
            when (c) {
                '{' -> {
                    if (depth == 0) {
                        val header = s.substring(stmtStart, i)
                        val end = matchBrace(i)
                        handleBlock(header, stmtStart, i, end)
                        // blokdan keyin: struct X {...} a; -> ';' gacha
                        i = end + 1
                        if (isTypeHeader(header)) {
                            var j = i
                            while (j < n && s[j] != ';' && s[j] != '{' && s[j] != '}') j++
                            val declEnd = if (j < n && s[j] == ';') j + 1 else i
                            val tname = if (header.trim().startsWith("typedef"))
                                Regex("([A-Za-z_][A-Za-z0-9_]*)\\s*(?:\\[[^\\]]*\\])?\\s*;?\\s*$").find(s.substring(i, declEnd))?.groupValues?.get(1)
                            else typeName(header)
                            tname?.let { types.add(TypeDecl(it, stmtStart, declEnd)) }
                            if (header.trim().startsWith("typedef")) typeName(header)?.let { types.add(TypeDecl(it, stmtStart, declEnd)) }
                            i = declEnd
                        }
                        stmtStart = i
                        continue
                    } else depth++
                }
                '}' -> { if (depth > 0) depth-- ; if (depth == 0) stmtStart = i + 1 }
                ';' -> if (depth == 0) {
                    handleStatement(s.substring(stmtStart, i), stmtStart, i + 1)
                    stmtStart = i + 1
                }
            }
            i++
        }
        return Scan(functions, prototypes, types)
    }

    private fun matchBrace(open: Int): Int {
        var d = 0
        var i = open
        while (i < s.length) {
            when (s[i]) {
                '{' -> d++
                '}' -> { d--; if (d == 0) return i }
            }
            i++
        }
        return s.length - 1
    }

    private fun isTypeHeader(h: String): Boolean {
        val t = h.trim()
        if (t.contains('(')) return false
        return typeKw.containsMatchIn(t)
    }

    private fun typeName(h: String): String? {
        val m = Regex("\\b(?:struct|class|union|enum(?:\\s+class|\\s+struct)?)\\s+([A-Za-z_][A-Za-z0-9_]*)").find(h)
        return m?.groupValues?.get(1)
    }

    private fun handleStatement(stmt: String, start: Int, end: Int) {
        val t = stmt.trim()
        if (t.isEmpty()) return
        // typedef / using
        if (t.startsWith("typedef")) {
            val name = Regex("([A-Za-z_][A-Za-z0-9_]*)\\s*(?:\\[[^\\]]*\\])?\\s*$").find(t)?.groupValues?.get(1)
                ?: Regex("\\(\\s*\\*\\s*([A-Za-z_][A-Za-z0-9_]*)\\s*\\)").find(t)?.groupValues?.get(1)
            if (name != null) types.add(TypeDecl(name, start, end))
            return
        }
        Regex("^using\\s+([A-Za-z_][A-Za-z0-9_]*)\\s*=").find(t)?.let { types.add(TypeDecl(it.groupValues[1], start, end)); return }
        // oldindan e'lon: struct X;
        Regex("^(?:struct|class|union)\\s+([A-Za-z_][A-Za-z0-9_]*)\\s*$").find(t)?.let { types.add(TypeDecl(it.groupValues[1], start, end)); return }
        // prototip: tip nom(param);
        parseSignature(stmt, start, allowTrailing = true)?.let { prototypes.add(it) }
    }

    private fun handleBlock(header: String, start: Int, braceAt: Int, end: Int) {
        if (isTypeHeader(header)) return
        parseSignature(header, start, allowTrailing = false)?.let { functions.add(it) }
    }

    /** "unsigned long foo(int a, char *b) const" -> Func yoki null */
    private fun parseSignature(raw: String, start: Int, allowTrailing: Boolean): Func? {
        val text = raw
        val close = text.lastIndexOf(')')
        if (close < 0) return null
        // ')' dan keyin faqat const/noexcept/override yoki (prototipda) atributlar bo'lishi mumkin
        val tail = text.substring(close + 1).trim()
        if (tail.isNotEmpty() && !tail.matches(Regex("(?:const|noexcept|override|final|\\s)*"))) return null
        // mos '(' ni topamiz
        var d = 0
        var open = -1
        var k = close
        while (k >= 0) {
            when (text[k]) {
                ')' -> d++
                '(' -> { d--; if (d == 0) { open = k; break } }
            }
            k--
        }
        if (open <= 0) return null
        val before = text.substring(0, open).trimEnd()
        val params = text.substring(open + 1, close)
        if (before.contains('=') || before.contains('(') || before.contains(')')) return null
        if (before.contains("::") || before.contains("template") || before.contains("operator")) return null
        if (before.contains('[') || before.contains('{') || before.contains('"')) return null
        val nameM = Regex("([A-Za-z_][A-Za-z0-9_]*)\\s*$").find(before) ?: return null
        val name = nameM.groupValues[1]
        if (name in keywords) return null
        val retPart = before.substring(0, nameM.range.first).trim()
        if (retPart.isEmpty()) return null              // ISR(...), SIGNAL(...) kabi makrolar
        val retTokens = retPart.split(Regex("[\\s*&]+")).filter { it.isNotEmpty() }
        if (retTokens.isEmpty()) return null
        if (retTokens.any { it in notTypeWords }) return null
        // qaytish turi oxirgi so'zi identifikator bo'lishi kerak
        if (!retTokens.last().matches(Regex("[A-Za-z_][A-Za-z0-9_<>,]*"))) return null
        // parametrlar ichida '{' bo'lmasin
        if (params.contains('{') || params.contains(';')) return null
        val retClean = retPart.replace(Regex("\\s+"), " ")
        val paramsClean = params.replace(Regex("\\s+"), " ").trim()
        val qual = if (tail.isNotEmpty()) " " + tail.replace(Regex("\\s+"), " ") else ""
        val sig = "$retClean $name($paramsClean)$qual"
        val key = name + "(" + normalizeParams(paramsClean) + ")"
        val proto = "$sig;"
        val hasDefault = paramsClean.contains('=')
        val leading = raw.length - raw.trimStart().length
        return Func(name, start + leading, proto, sig, key, hasDefault)
    }

    private fun normalizeParams(p: String): String {
        if (p.isBlank() || p.trim() == "void") return ""
        return p.split(',').joinToString(",") { part ->
            val t = part.substringBefore('=').trim()
            // oxirgi identifikator (nom) ni olib tashlaymiz, faqat turi qolsin
            val noName = t.replace(Regex("([A-Za-z_][A-Za-z0-9_]*)\\s*((?:\\[[^\\]]*\\])*)$")) { m ->
                val before = t.substring(0, m.range.first).trim()
                if (before.isEmpty() || before.endsWith("::")) m.value else m.groupValues[2]
            }
            noName.replace(Regex("\\s+"), "")
        }
    }

    companion object {
        private val typeKw = Regex("^(?:typedef\\s+)?(?:struct|class|union|enum)\\b|\\b(?:struct|class|union|enum)\\s+[A-Za-z_]")
        private val keywords = setOf("if", "for", "while", "switch", "return", "sizeof", "catch", "do", "else", "case", "defined", "alignof", "decltype", "static_assert")
        private val notTypeWords = setOf("return", "else", "new", "delete", "throw", "goto", "case", "typedef", "using", "namespace")
    }
}
