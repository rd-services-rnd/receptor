package receptor.core.modules.screen

import receptor.core.modules.hasAtMostCodePoints
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import receptor.core.modules.ModulePackageName
import java.util.Locale

@Serializable
data class Window(
    val id: Int,
    val type: WindowType,
    @SerialName("package") val packageName: String?,
    val active: Boolean,
    val locales: List<String>,
    val texts: List<String>,
    val fields: List<Field>? = null,
) {
    init {
        require(packageName == null || ModulePackageName.isValid(packageName))
        require(locales.size <= ScreenLimits.WINDOW_MAX_LOCALES)
        locales.forEach { Locale.Builder().setLanguageTag(it) }
        require(texts.size <= ScreenLimits.WINDOW_MAX_TEXTS)
        require(texts.all { it.hasAtMostCodePoints(ScreenLimits.WINDOW_TEXT_MAX_CODE_POINTS) })
    }
}
