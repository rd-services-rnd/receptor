package receptor.core.prefs

import kotlinx.serialization.Serializable
import receptor.core.ReceptorJson
import receptor.core.cli.Outbound
import receptor.core.policy.AgentRecord
import receptor.core.policy.AgentSettings
import receptor.core.policy.CodeAccess
import receptor.core.policy.InternetAccess
import receptor.core.policy.ModeChoice
import receptor.core.policy.RiskyAbilityId

@Serializable
data class StoredAgent(
    val mode: String,
    val asksEveryStep: Boolean,
    val acts: Boolean,
    val anyApp: Boolean,
    val asking: List<String>,
    val asksAfterReading: Boolean,
    val code: String,
    val internet: String,
    val riskyAbilities: List<String> = emptyList(),
) {
    companion object {
        fun toStored(record: AgentRecord): String = ReceptorJson.encodeToString(serializer(), StoredAgent(
            mode = record.choice.key,
            asksEveryStep = record.settings.asksEveryStep,
            acts = record.settings.canAct,
            anyApp = record.settings.canUseAnyApp,
            asking = Outbound.entries.filter { it in record.settings.asking }.map { it.key },
            asksAfterReading = record.settings.asksAfterReading,
            code = record.settings.code.key,
            internet = record.settings.internet.key,
            riskyAbilities = RiskyAbilityId.entries.filter { it in record.settings.riskyAbilities }.map { it.key },
        ))

        fun parse(stored: String?, recordInputFailure: (String) -> Unit): AgentRecord? {
            if (stored == null) return null
            val parsed = runCatching { ReceptorJson.decodeFromString(serializer(), stored) }.getOrNull()
            val record = parsed?.toRecord()
            if (record == null) recordInputFailure("Invalid stored agent")
            return record
        }

        private fun StoredAgent.toRecord(): AgentRecord? {
            val choice = ModeChoice.find(mode) ?: return null
            val code = CodeAccess.find(code) ?: return null
            val internet = InternetAccess.find(internet) ?: return null
            if (!AgentSettings.matchesCodeAndInternet(code, internet) || !AgentSettings.matchesAskingAndCode(asksEveryStep, code)) return null
            val kinds = asking.map { key -> Outbound.entries.firstOrNull { it.key == key } ?: return null }.toSet()
            val abilities = riskyAbilities.map { RiskyAbilityId.find(it) ?: return null }.toSet()
            return AgentRecord(choice, AgentSettings(asksEveryStep, acts, anyApp, kinds, asksAfterReading, code, internet, abilities))
        }
    }
}
