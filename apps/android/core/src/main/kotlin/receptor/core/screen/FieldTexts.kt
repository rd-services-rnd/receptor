package receptor.core.screen

class FieldTexts(
    private val hint: String?,
    private val description: String?,
    private val text: String?,
    private val isPassword: Boolean,
    private val isProtected: Boolean,
    private val labelledBy: String?,
) {
    fun isLabelled(label: String): Boolean = !isProtected &&
        listOfNotNull(hint, description, text?.takeUnless { isPassword }, labelledBy)
            .any { it.trim().equals(label, true) || it.contains(label, true) }
}
