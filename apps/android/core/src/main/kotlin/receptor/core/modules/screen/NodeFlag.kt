package receptor.core.modules.screen

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class NodeFlag {
    @SerialName("clickable") CLICKABLE,
    @SerialName("long_clickable") LONG_CLICKABLE,
    @SerialName("scrollable") SCROLLABLE,
    @SerialName("editable") EDITABLE,
    @SerialName("password") PASSWORD,
    @SerialName("visible") VISIBLE,
    @SerialName("focused") FOCUSED,
    @SerialName("enabled") ENABLED,
    @SerialName("checkable") CHECKABLE,
    @SerialName("checked") CHECKED,
    @SerialName("selected") SELECTED,
}
