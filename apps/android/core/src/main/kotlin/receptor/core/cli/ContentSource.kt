package receptor.core.cli

import receptor.core.abilities.AbilityId
import receptor.core.cli.ContentQueryInput.Ability
import receptor.core.features.Feature

enum class ContentSource(val ability: Ability, private val holdsOthersText: Boolean, val feature: Feature? = null, val ownCommands: String? = null) {
    CONTACTS(Ability.Required(AbilityId.CONTACTS), holdsOthersText = false, ownCommands = "receptor contacts search and receptor contacts get"),
    CALENDAR(Ability.Required(AbilityId.CONTACTS), holdsOthersText = true, ownCommands = "receptor calendar list and receptor calendar events"),
    MESSAGES(Ability.Required(AbilityId.MESSAGES), holdsOthersText = true, feature = Feature.TEXT_MESSAGES),
    MEDIA(Ability.Required(AbilityId.FILES), holdsOthersText = true, ownCommands = "receptor photos search and receptor photos get"),
    OTHER(Ability.None, holdsOthersText = false),
    ;

    companion object {
        private const val AUTHORITY_ENDS = "/\\?#"
        private val MESSAGE_AUTHORITIES = setOf("sms", "mms", "mms-sms")
        private val CONTACT_AUTHORITIES = setOf("com.android.contacts", "contacts", "icc", "com.android.simphonebook")
        private const val MAIL_MARK = "mail"
        private const val HEX_DIGITS = "0123456789abcdefABCDEF"

        fun toAuthority(uri: String): String =
            decodePercent(uri.removePrefix("content://").takeWhile { it !in AUTHORITY_ENDS }).substringAfterLast('@')

        fun isUntrusted(uri: String): Boolean {
            val authority = toAuthority(uri)
            return ofAuthority(authority).holdsOthersText || MAIL_MARK in authority
        }

        fun of(uri: String): ContentSource = ofAuthority(toAuthority(uri))

        private fun ofAuthority(authority: String): ContentSource {
            return when {
                authority in CONTACT_AUTHORITIES -> CONTACTS
                authority == "com.android.calendar" -> CALENDAR
                authority in MESSAGE_AUTHORITIES -> MESSAGES
                authority == "media" -> MEDIA
                else -> OTHER
            }
        }

        private fun decodePercent(text: String): String {
            if ('%' !in text) return text
            val bytes = java.io.ByteArrayOutputStream()
            var i = 0
            while (i < text.length) {
                val escape = if (text[i] == '%' && i + 2 < text.length) text.substring(i + 1, i + 3) else null
                if (escape != null && escape.all { it in HEX_DIGITS }) {
                    bytes.write(escape.toInt(16))
                    i += 3
                } else {
                    bytes.write(text[i].toString().toByteArray(Charsets.UTF_8))
                    i += 1
                }
            }
            return bytes.toString(Charsets.UTF_8)
        }
    }
}
