package receptor.core.connection

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class PhoneRefusal {
    @SerialName("signed_out_reused") SIGNED_OUT_REUSED,
    @SerialName("signed_out_idle") SIGNED_OUT_IDLE,
    @SerialName("revoked") REVOKED,
    @SerialName("agent_paused") AGENT_PAUSED,
    @SerialName("phone_paused") PHONE_PAUSED,
    @SerialName("unknown_token") UNKNOWN_TOKEN,
    @SerialName("signin_unfinished") SIGNIN_UNFINISHED,
}
