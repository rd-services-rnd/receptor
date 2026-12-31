package receptor.core.setup

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
sealed interface SetupStart {
    val openedAtMs: Long get() = 0

    @Serializable @SerialName("first_launch")
    data object FirstLaunch : SetupStart

    @Serializable @SerialName("first_from_home")
    data object FirstFromHome : SetupStart

    @Serializable @SerialName("another_app")
    data class AnotherApp(override val openedAtMs: Long) : SetupStart

    @Serializable @SerialName("reconnect")
    data class Reconnect(val connectionId: String, override val openedAtMs: Long) : SetupStart
}
