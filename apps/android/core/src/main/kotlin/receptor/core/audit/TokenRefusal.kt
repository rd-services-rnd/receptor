package receptor.core.audit

sealed interface TokenRefusal {
    val outcome: String
    val detail: String

    data object UnknownToken : TokenRefusal {
        override val outcome = "unknown_token"
        override val detail = ""
    }

    data class OtherAddress(val client: String) : TokenRefusal {
        override val outcome = OTHER_ADDRESS
        override val detail = client
    }

    companion object {
        private const val OTHER_ADDRESS = "other_address"

        fun find(detail: String, outcome: String): TokenRefusal? = when (outcome) {
            UnknownToken.outcome -> UnknownToken
            OTHER_ADDRESS -> OtherAddress(detail)
            else -> null
        }
    }
}
