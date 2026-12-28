package receptor.core.modules

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.modules.ModuleDeclarationFailure.Field
import receptor.core.modules.ModuleDeclarationFailure.Reason
import receptor.core.modules.ModuleDeclarationLimits as Limits
import receptor.core.modules.ModuleInterface.Standard
import receptor.core.policy.CodeAccess
import receptor.core.policy.InternetAccess
import receptor.core.policy.RiskyAbilityId
import java.util.Collections

data class SettingLabel(val id: String, val target: ModuleInterface, val title: String, val description: String)
data class DeclaredSwitch(val label: SettingLabel, val ability: RiskyAbilityId)
data class GrantChoice(val id: String, val title: String)
data class DeclaredGrant(val label: SettingLabel, val choices: List<GrantChoice>)

@ConsistentCopyVisibility
data class DeclaredSettings private constructor(
    val switches: List<DeclaredSwitch>,
    val grants: List<DeclaredGrant>,
    val activity: String?,
) {
    val isEmpty get() = switches.isEmpty() && grants.isEmpty() && activity == null

    internal fun writeTo(builder: JsonObjectBuilder) = with(builder) {
        if (switches.isNotEmpty()) put(Field.SWITCHES.key, JsonArray(switches.map { item ->
            buildJsonObject {
                putLabel(item.label)
                put(Field.LEVEL.key, item.ability.level.name.lowercase())
            }
        }))
        if (grants.isNotEmpty()) put(Field.GRANTS.key, JsonArray(grants.map { grant ->
            buildJsonObject {
                putLabel(grant.label)
                put(Field.CHOICES.key, JsonArray(grant.choices.map { choice ->
                    buildJsonObject {
                        put(Field.ID.key, choice.id)
                        put(Field.TITLE.key, choice.title)
                    }
                }))
            }
        }))
        activity?.let { put(Field.SETTINGS_ACTIVITY.key, it) }
    }

    private fun JsonObjectBuilder.putLabel(label: SettingLabel) {
        put(Field.ID.key, label.id)
        put(Field.INTERFACE.key, label.target.key)
        put(Field.TITLE.key, label.title)
        put(Field.DESCRIPTION.key, label.description)
    }

    companion object {
        const val MAX_SETTINGS = 16
        const val MAX_CHOICES = 8
        const val MAX_ACTIVITY = 255

        internal fun combine(parts: List<DeclaredSettings>): DeclaredSettings {
            val activities = parts.mapNotNull { it.activity }
            if (activities.size > 1) fail(Field.SETTINGS_ACTIVITY, Reason.DUPLICATE)
            return create(parts.flatMap { it.switches }, parts.flatMap { it.grants }, activities.singleOrNull())
        }

        internal fun parse(document: JsonObject, interfaces: Set<ModuleInterface>, slot: Boolean): DeclaredSettings {
            val switches = document.items(Field.SWITCHES).map { item ->
                val label = item.label(interfaces)
                val provider = ModuleInterface.findStandard(label.target) ?: fail(Field.INTERFACE, Reason.UNSUPPORTED)
                val ability = RiskyAbilityId.entries.singleOrNull { it.key == label.id && it.feature == provider.feature }
                    ?: fail(Field.SWITCHES, Reason.UNSUPPORTED)
                if (item.required(Field.LEVEL).parseString(Field.LEVEL, Limits.MAX_ID_CHARS) != ability.level.name.lowercase()) {
                    fail(Field.LEVEL, Reason.INVALID)
                }
                DeclaredSwitch(label, ability)
            }
            val grants = document.items(Field.GRANTS).map { item ->
                val label = item.label(interfaces)
                if (label.target != Standard.CODE.version) fail(Field.GRANTS, Reason.UNSUPPORTED)
                val ids = when (label.id) {
                    CodeAccess.STATUS_KEY -> CodeAccess.entries.map { it.key }
                    InternetAccess.STATUS_KEY -> InternetAccess.entries.map { it.key }
                    else -> fail(Field.GRANTS, Reason.UNSUPPORTED)
                }
                val choices = item.readArray(Field.CHOICES, MAX_CHOICES).map {
                    val choice = it as? JsonObject ?: fail(Field.CHOICES, Reason.INVALID)
                    GrantChoice(choice.id(), choice.text(Field.TITLE, Limits.MAX_TITLE_CODE_POINTS))
                }
                if (choices.map { it.id } != ids) fail(Field.CHOICES, Reason.INVALID)
                DeclaredGrant(label, Collections.unmodifiableList(choices))
            }
            val activity = document[Field.SETTINGS_ACTIVITY.key]?.parseString(Field.SETTINGS_ACTIVITY, MAX_ACTIVITY)
            if (activity != null && ('.' !in activity || !ModulePackageName.isValid(activity))) {
                fail(Field.SETTINGS_ACTIVITY, Reason.INVALID)
            }
            val settings = create(switches, grants, activity)
            if (slot && !settings.isEmpty) fail(Field.SLOT, Reason.INVALID)
            return settings
        }

        private fun create(switches: List<DeclaredSwitch>, grants: List<DeclaredGrant>, activity: String?): DeclaredSettings {
            if (switches.distinctBy { it.label.id }.size != switches.size) fail(Field.SWITCHES, Reason.DUPLICATE)
            if (grants.distinctBy { it.label.id }.size != grants.size) fail(Field.GRANTS, Reason.DUPLICATE)
            return DeclaredSettings(
                Collections.unmodifiableList(switches.sortedBy { it.label.id }),
                Collections.unmodifiableList(grants.sortedBy { it.label.id }),
                activity,
            )
        }

        private fun JsonObject.items(field: Field): List<JsonObject> =
            if (field.key !in this) emptyList() else readArray(field, MAX_SETTINGS).map {
                it as? JsonObject ?: fail(field, Reason.INVALID)
            }

        private fun JsonObject.label(interfaces: Set<ModuleInterface>): SettingLabel {
            val key = required(Field.INTERFACE).parseString(Field.INTERFACE, Limits.MAX_INTERFACE_KEY_CHARS)
            val target = interfaces.singleOrNull { it.key == key } ?: fail(Field.INTERFACE, Reason.INVALID)
            return SettingLabel(id(), target, text(Field.TITLE, Limits.MAX_TITLE_CODE_POINTS), text(Field.DESCRIPTION, Limits.MAX_DESCRIPTION_CODE_POINTS))
        }

        private fun JsonObject.id() = required(Field.ID).parseString(Field.ID, Limits.MAX_ABILITY_ID_CHARS)

        private fun JsonObject.text(field: Field, max: Int): String =
            readString(field, max, Limits.displayTextPattern).also {
                if (ModuleQuote.singleLine(it, max) != it) fail(field, Reason.INVALID)
            }
    }
}
