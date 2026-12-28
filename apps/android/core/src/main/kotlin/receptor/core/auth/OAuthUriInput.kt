package receptor.core.auth

import receptor.core.http.isLoopbackHost

import java.net.URI

sealed interface OAuthUriInput {
    val value: String
    val host: String?
    val receiver: String?
    val isRedirectAllowed: Boolean

    class Invalid(override val value: String) : OAuthUriInput {
        override val host: String? = null
        override val receiver: String? = null
        override val isRedirectAllowed = false
    }

    class Parsed(override val value: String, private val uri: URI) : OAuthUriInput {
        override val host: String? get() = uri.host
        override val receiver: String? get() = when (val scheme = uri.scheme?.lowercase()) {
            null -> null
            in WEB_SCHEMES -> host
            else -> "$scheme://"
        }
        override val isRedirectAllowed: Boolean get() {
            if (uri.fragment != null) return false
            return when (uri.scheme?.lowercase()) {
                "https" -> host != null
                "http" -> isLoopbackHost(host)
                null, "javascript", "data", "file" -> false
                else -> uri.scheme.contains('.')
            }
        }

        fun matchesLoopbackRedirect(other: Parsed): Boolean =
            uri.scheme == "http" && other.uri.scheme == "http" && isLoopbackHost(host) && host == other.host &&
                uri.rawPath == other.uri.rawPath && uri.rawQuery == other.uri.rawQuery
    }

    fun matchesRedirect(other: OAuthUriInput): Boolean = value == other.value ||
        (this is Parsed && other is Parsed && matchesLoopbackRedirect(other))

    companion object {
        private val WEB_SCHEMES = setOf("https", "http")

        fun parse(value: String, recordInputFailure: (String) -> Unit): OAuthUriInput = try {
            Parsed(value, URI(value))
        } catch (e: Exception) {
            recordInputFailure("Invalid OAuth URI")
            Invalid(value)
        }
    }
}
