package receptor.core.modules.screen

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class WindowType {
    @SerialName("application") APPLICATION,
    @SerialName("input_method") INPUT_METHOD,
    @SerialName("system") SYSTEM,
    @SerialName("accessibility_overlay") ACCESSIBILITY_OVERLAY,
    @SerialName("split_divider") SPLIT_DIVIDER,
}
