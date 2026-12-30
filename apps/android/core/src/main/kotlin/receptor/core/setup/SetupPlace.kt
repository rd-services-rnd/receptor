package receptor.core.setup

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import receptor.core.FailureRecorder
import receptor.core.ReceptorJson
import receptor.core.connect.ConnectClient
import receptor.core.connect.FirstQuestion

@Serializable
sealed interface SetupPlace {
    @Serializable @SerialName("question")
    data object Question : SetupPlace

    @Serializable @SerialName("everything_it_can_do")
    data object EverythingItCanDo : SetupPlace

    @Serializable @SerialName("which_app")
    data object WhichApp : SetupPlace

    @Serializable @SerialName("where_it_runs")
    data object WhereItRuns : SetupPlace

    @Serializable @SerialName("sign_in")
    data class SignIn(val client: ConnectClient) : SetupPlace

    fun previous(): SetupPlace? = when (this) {
        Question -> null
        EverythingItCanDo, WhichApp -> Question
        WhereItRuns -> WhichApp
        is SignIn -> when (client) {
            ConnectClient.CLAUDE, ConnectClient.CHATGPT -> WhichApp
            ConnectClient.CLAUDE_CODE, ConnectClient.OTHER -> WhereItRuns
        }
    }

    fun skipSignIn(isDone: Boolean): SetupPlace = if (isDone && this is SignIn) previous() ?: Question else this

    fun toJson(): String = ReceptorJson.encodeToString(serializer(), this)

    companion object {
        fun resume(question: FirstQuestion?, client: ConnectClient?): SetupPlace = when {
            question == null -> Question
            client == null -> WhichApp
            else -> SignIn(client)
        }

        fun parse(saved: String, recordFailure: FailureRecorder): SetupPlace =
            runCatching { ReceptorJson.decodeFromString(serializer(), saved) }
                .getOrElse { Question.also { recordFailure("Unreadable set-up page") } }
    }
}
