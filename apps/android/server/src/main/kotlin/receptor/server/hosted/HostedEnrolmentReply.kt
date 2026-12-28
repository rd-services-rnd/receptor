package receptor.server.hosted

import io.ktor.http.HttpStatusCode
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import receptor.core.ReceptorJson
import receptor.core.gateway.HostedEnrolment

internal object HostedEnrolmentReply {
    const val SIGN_IN_AGAIN = "Sign in again to get this phone's Receptor address."
    const val NOT_ACCEPTED = "Receptor's servers didn't accept the sign-in"
    const val NOT_SET_UP = "Receptor's servers couldn't set up this phone's address"
    private val SIGN_IN_ERRORS = setOf("sign_in_again", "sign_in_required")

    open class Failed(val ownerText: String) : IllegalStateException(ownerText)

    class SignInRefused : Failed(SIGN_IN_AGAIN)

    fun parse(status: Int, text: String, control: String): HostedEnrolment {
        val isForbidden = status == HttpStatusCode.Forbidden.value
        if (isForbidden && findErrorLeavingUnreadableToStatus(text) in SIGN_IN_ERRORS) throw SignInRefused()
        if (status != HttpStatusCode.OK.value) throw Failed(if (isForbidden) NOT_ACCEPTED else NOT_SET_UP)
        val fields = ReceptorJson.parseToJsonElement(text) as JsonObject
        fun content(key: String) = (fields[key] as? JsonPrimitive)?.content
            ?: throw Failed(NOT_SET_UP)
        return HostedEnrolment(control, content("id"), content("secret"), content("host"))
    }

    private fun findErrorLeavingUnreadableToStatus(text: String): String? =
        ((runCatching { ReceptorJson.parseToJsonElement(text) }.getOrNull() as? JsonObject)?.get("error") as? JsonPrimitive)?.takeIf { it.isString }?.content
}
