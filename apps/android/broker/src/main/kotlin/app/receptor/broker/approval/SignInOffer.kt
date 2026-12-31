package app.receptor.broker.approval

import androidx.annotation.StringRes
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.ui.screens.setup.notificationsOn
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.abilities.GrantFacts
import app.receptor.broker.health.HealthAccess
import app.receptor.broker.health.HealthRecordTypes
import app.receptor.broker.ui.getStringWithArgs
import app.receptor.broker.ui.toCountedStringId
import receptor.core.abilities.AbilityId
import receptor.core.abilities.HealthChoice
import receptor.core.connect.FirstQuestion
import receptor.core.shared.SharedFiles
import receptor.core.shared.SharedItem

private const val STEPS_NOUN = "steps"

data class SignInOffer(val ability: AbilityId, val items: List<SharedItem> = emptyList(), val details: List<String> = emptyList(), @StringRes val title: Int? = null) {
    val signedText: String get() = "${ability.key} ${items.joinToString(",") { it.id }}"

    fun isAllOf(shared: Set<AbilityId>): Boolean = shared == setOf(ability)

    companion object {
        internal fun find(app: BrokerApp): SignInOffer? =
            findPendingQuestion(app)?.let { build(it, Abilities.getGrantFacts(app), app.sharedFiles.owner.get(), app::getStringWithArgs) }

        internal fun findShared(app: BrokerApp, question: FirstQuestion, connectionId: String): SignInOffer? =
            build(question, Abilities.getGrantFacts(app), app.sharedFiles.owner.get(), app::getStringWithArgs) { it.isSharedWith(connectionId) }

        internal fun findAgain(app: BrokerApp, connectionId: String): SignInOffer? = app.prefs.findSetupPlace().findQuestion(connectionId)?.let { question ->
            build(question, Abilities.getGrantFacts(app), app.sharedFiles.owner.get(), app::getStringWithArgs) { isNotShared(it) || it.isSharedWith(connectionId) }
        }

        internal fun listShared(app: BrokerApp, offer: SignInOffer?): Set<AbilityId> =
            Abilities.listChosen(app).filterNot { it.needsAgentOptIn }.toSet() + setOfNotNull(offer?.ability)

        private fun isNotShared(item: SharedItem): Boolean = item.connectionIds.isEmpty()

        fun build(question: FirstQuestion, facts: GrantFacts, files: SharedFiles, getText: (Int, List<Any>) -> String, isOffered: (SharedItem) -> Boolean = ::isNotShared): SignInOffer? {
            val ability = question.ability ?: return null
            return when {
                ability == AbilityId.FILES -> buildFiles(files, isOffered, getText)
                Abilities.findStepBeforeUse(facts, setOf(ability)) != null -> null
                ability == AbilityId.HEALTH -> buildHealth(question, facts.health)
                ability == AbilityId.USAGE -> SignInOffer(ability, details = listOf(getText(R.string.approval_screen_time_details, emptyList())), title = R.string.approval_screen_time)
                else -> SignInOffer(ability)
            }
        }

        private fun buildFiles(files: SharedFiles, isOffered: (SharedItem) -> Boolean, getText: (Int, List<Any>) -> String): SignInOffer? {
            val items = files.items.filter(isOffered)
            val names = items.map { if (it.isFolder) getText(R.string.approval_folder, listOf(it.name)) else it.name }
            val count = files.photos.size
            val photos = getText(toCountedStringId(R.string.approval_photos_one, R.string.approval_photos_other, count), listOf(count)).takeIf { count > 0 }
            val details = names + listOfNotNull(photos)
            return if (details.isEmpty()) null else SignInOffer(AbilityId.FILES, items, details)
        }

        private fun buildHealth(question: FirstQuestion, health: GrantFacts.HealthFacts): SignInOffer? {
            val needed = question.healthType?.let(HealthRecordTypes.all::getValue)
            val canAnswer = needed == null || HealthAccess.of(health.chosen, health.held).canRead(needed)
            if (!canAnswer) return null
            val nouns = listHealthNouns(health)
            if (nouns == listOf(STEPS_NOUN)) return SignInOffer(AbilityId.HEALTH, title = R.string.setup_health_scope)
            return SignInOffer(AbilityId.HEALTH, details = listOf(nouns.joinToString(", ")).filter(String::isNotEmpty))
        }

        private fun listHealthNouns(health: GrantFacts.HealthFacts): List<String> =
            HealthChoice.listUsable(health.chosen, health.held).mapNotNull(HealthRecordTypes::findNounByPermission).distinct().sorted()
    }
}

internal fun mustBeToldToReturn(app: BrokerApp): Boolean = findPendingQuestion(app) != null && !app.prefs.findSetupPlace().isOnComputer && !notificationsOn(app)

internal fun findPendingQuestion(app: BrokerApp): FirstQuestion? =
    app.prefs.findSetupPlace().question.takeIf { app.auth.connections().isEmpty() }
