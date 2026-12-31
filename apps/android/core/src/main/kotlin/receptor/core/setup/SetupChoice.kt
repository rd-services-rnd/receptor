package receptor.core.setup

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import receptor.core.connect.ConnectClient
import receptor.core.connect.ConnectStep
import receptor.core.connect.FirstQuestion

@Serializable
sealed interface SetupChoice {
    val changesOnlyTheSteps: Boolean get() = this == AlreadyAdded || this == FirstTime || this == Computer

    @Serializable @SerialName("sign_in_first")
    data object SignInFirst : SetupChoice

    @Serializable @SerialName("asked")
    data class Asked(val question: FirstQuestion) : SetupChoice

    @Serializable @SerialName("app")
    data class App(val client: ConnectClient) : SetupChoice

    @Serializable @SerialName("already_added")
    data object AlreadyAdded : SetupChoice

    @Serializable @SerialName("first_time")
    data object FirstTime : SetupChoice

    @Serializable @SerialName("computer")
    data object Computer : SetupChoice

    @Serializable @SerialName("other_way")
    data class OtherWay(val step: ConnectStep) : SetupChoice
}
