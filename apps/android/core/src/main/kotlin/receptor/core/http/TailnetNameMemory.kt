package receptor.core.http

class TailnetNameMemory(private val findSaved: () -> String?, private val save: (String) -> Unit) {
    fun find(): String? = findSaved()

    fun updateFromLookup(lookUp: () -> String?): String? {
        val saved = findSaved()
        val found = lookUp() ?: return saved
        if (found != saved) save(found)
        return found
    }
}
