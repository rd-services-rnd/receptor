package receptor.core.agents

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import receptor.core.findText
import receptor.core.findTrueOrFalse
import receptor.core.findWholeNumber

data class ConnectedAgent(val id: String, val appHost: String, val isSignedIn: Boolean, val phones: List<ConnectedPhone>) {
    val others: List<ConnectedPhone> get() {
        val others = phones.filterNot { it.isThisPhone }.sortedByDescending { it.mayBeReplaced }
        val repeated = others.groupingBy { it.name.lowercase() }.eachCount().filterValues { it > 1 }.keys
        return others.map { it.copy(isRepeated = it.name.lowercase() in repeated) }
    }

    val hasThisPhone: Boolean get() = phones.any { it.isThisPhone && !it.isSignedOut }

    companion object {
        const val SIGNED_IN = "signed_in"
        const val SIGNED_OUT = "signed_out"
        private val ID_SHAPE = Regex("^[0-9A-Za-z_-]{1,128}$")

        fun parseList(fields: JsonObject): List<ConnectedAgent>? =
            (fields["agents"] as? JsonArray)?.map { parse(it as? JsonObject ?: return null) ?: return null }

        private fun parse(fields: JsonObject): ConnectedAgent? {
            val phones = (fields["phones"] as? JsonArray)?.map { ConnectedPhone.parse(it as? JsonObject ?: return null) ?: return null }
            return ConnectedAgent(
                id = fields.findText("id")?.takeIf(ID_SHAPE::matches) ?: return null,
                appHost = fields.findText("appHost") ?: return null,
                isSignedIn = when (fields.findText("state")) {
                    SIGNED_IN -> true
                    SIGNED_OUT -> false
                    else -> return null
                },
                phones = phones ?: return null,
            )
        }
    }
}

data class ConnectedPhone(
    val device: String,
    val name: String,
    val lastSeenAtMs: Long?,
    val isThisPhone: Boolean = false,
    val isSignedOut: Boolean = false,
    val mayBeReplaced: Boolean = false,
    val isRepeated: Boolean = false,
) {
    val shownName: String get() = name.filterNot(Char::isISOControl)
    val handle: String get() = if (isRepeated) " ($device)" else ""
    val label: String get() = (if (hasPlainName) name else "“$shownName”") + handle
    val rowName: String get() = if (isRepeated) device.filterNot(Char::isISOControl) else shownName
    val hasPlainName: Boolean get() = PLAIN_NAME.matches(name)

    companion object {
        private val PLAIN_NAME = Regex("^(Pixel|iPhone|iPad|Galaxy|OnePlus|Nothing Phone|Xperia|Moto)( [0-9A-Za-z+()]+)*$")

        fun parse(fields: JsonObject): ConnectedPhone? = ConnectedPhone(
            device = fields.findText("device")?.takeIf { it.isNotBlank() } ?: return null,
            name = fields.findText("name")?.takeIf { it.isNotBlank() } ?: return null,
            lastSeenAtMs = fields.findWholeNumber("lastSeenAtMs"),
            isThisPhone = fields.findTrueOrFalse("isThisPhone") ?: return null,
            isSignedOut = fields.findTrueOrFalse("isSignedOut") ?: return null,
            mayBeReplaced = fields.findTrueOrFalse("mayBeReplaced") ?: return null,
        )
    }
}
