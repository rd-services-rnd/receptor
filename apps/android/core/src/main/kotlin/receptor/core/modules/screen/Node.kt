package receptor.core.modules.screen

import receptor.core.modules.hasAtMostCodePoints
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import receptor.core.modules.ModulePackageName

@Serializable
data class Node(
    val id: Int,
    val parent: Int?,
    @SerialName("package") val packageName: String,
    val bounds: Bounds,
    val flags: Set<NodeFlag>,
    val text: String? = null,
    val desc: String? = null,
    val res: String? = null,
    val role: String? = null,
    @SerialName("class") val className: String? = null,
    val hint: String? = null,
    val labelFor: Int? = null,
) {
    init {
        require(id > 0 && (parent == null || parent > 0) && (labelFor == null || labelFor > 0))
        require(ModulePackageName.isValid(packageName))
        require(listOfNotNull(text, desc, res, role, hint).all { it.hasAtMostCodePoints(ScreenLimits.NODE_TEXT_MAX_CODE_POINTS) })
        require(className == null || className.hasAtMostCodePoints(ScreenLimits.NODE_CLASS_MAX_CODE_POINTS))
        require(NodeFlag.PASSWORD !in flags || text == null)
    }

    fun toField() = Field(res, className, bounds)
}
