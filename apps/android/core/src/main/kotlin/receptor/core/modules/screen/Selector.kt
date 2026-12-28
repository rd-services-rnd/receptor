package receptor.core.modules.screen

import receptor.core.modules.hasAtMostCodePoints
import kotlinx.serialization.Serializable

@Serializable
data class Selector(
    val text: String? = null,
    val contains: String? = null,
    val desc: String? = null,
    val res: String? = null,
    val role: String? = null,
    val nth: Int? = null,
) {
    init {
        require(listOfNotNull(text, contains, desc, res).isNotEmpty())
        require(listOfNotNull(text, contains, desc, res, role).all { it.hasAtMostCodePoints(ScreenLimits.SELECTOR_TEXT_MAX_CODE_POINTS) })
        require(nth == null || nth > 0)
    }

    fun matches(node: Node): Boolean =
        (text == null || text.equals(node.text, ignoreCase = true)) &&
            (contains == null || node.text?.contains(contains, ignoreCase = true) == true) &&
            (desc == null || desc.equals(node.desc, ignoreCase = true)) &&
            (res == null || res == node.res) &&
            (role == null || role == node.role)
}
