package uz.ardumobil.engine.compile

/** GitHub Release tegidan (masalan "v1.0.27") build raqamini oladi. */
object AppVersion {
    fun buildOf(tag: String?): Int? {
        if (tag.isNullOrBlank()) return null
        return Regex("(\\d+)\\s*$").find(tag.trim())?.groupValues?.get(1)?.toIntOrNull()
    }

    fun isNewer(tag: String?, currentBuild: Int): Boolean {
        val b = buildOf(tag) ?: return false
        return b > currentBuild
    }
}
