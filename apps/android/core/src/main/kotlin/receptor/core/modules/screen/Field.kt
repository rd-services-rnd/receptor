package receptor.core.modules.screen

import receptor.core.modules.hasAtMostCodePoints
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class Field(val res: String?, @SerialName("class") val className: String?, val bounds: Bounds) {
    init {
        require(res == null || res.hasAtMostCodePoints(ScreenLimits.NODE_TEXT_MAX_CODE_POINTS))
        require(className == null || className.hasAtMostCodePoints(ScreenLimits.NODE_CLASS_MAX_CODE_POINTS))
    }
    fun matches(other: Field): Boolean =
        res == other.res && className == other.className && (res != null || bounds == other.bounds)
}
