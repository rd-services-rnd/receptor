package receptor.core.connection

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class SignInState {
    @SerialName("valid") VALID,
    @SerialName("ends_soon") ENDS_SOON,
    @SerialName("signed_out") SIGNED_OUT,
}
