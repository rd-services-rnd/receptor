package app.receptor.broker.approval

import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.abilities.GrantFacts
import app.receptor.broker.health.HealthAccess
import app.receptor.broker.health.HealthRecordTypes
import app.receptor.broker.ui.getCountedString
import receptor.core.abilities.AbilityId
import receptor.core.abilities.HealthChoice
import receptor.core.connect.FirstQuestion
import receptor.core.shared.SharedFiles
import receptor.core.shared.SharedItem

data class SignInOffer(val ability: AbilityId, val items: List<SharedItem> = emptyList(), val details: List<String> = emptyList()) {
    val signedText: String get() = "${ability.key} ${items.joinToString(",") { it.id }}"

    fun isAllOf(shared: Set<AbilityId>): Boolean = shared == setOf(ability)

    companion object {
        internal fun find(app: BrokerApp): SignInOffer? {
            val question = findPendingQuestion(app) ?: return null
            return build(question, Abilities.getGrantFacts(app), app.sharedFiles.owner.get()) {
                app.resources.getCountedString(R.string.files_photo_count_one, R.string.files_photo_count_other, it, it)
            }
        }

        fun build(question: FirstQuestion, facts: GrantFacts, files: SharedFiles, toPhotoCount: (Int) -> String): SignInOffer? {
            val ability = question.ability ?: return null
            return when {
                ability == AbilityId.FILES -> buildFiles(files, toPhotoCount)
                Abilities.findStepBeforeUse(facts, setOf(ability)) != null -> null
                ability == AbilityId.HEALTH -> buildHealth(question, facts.health)
                else -> SignInOffer(ability)
            }
        }

        private fun buildFiles(files: SharedFiles, toPhotoCount: (Int) -> String): SignInOffer? {
            val items = files.items.filter { it.connectionIds.isEmpty() }
            val photos = files.photos.size.takeIf { it > 0 }?.let(toPhotoCount)
            val details = items.map { it.name } + listOfNotNull(photos)
            return if (details.isEmpty()) null else SignInOffer(AbilityId.FILES, items, details)
        }

        private fun buildHealth(question: FirstQuestion, health: GrantFacts.HealthFacts): SignInOffer? {
            val needed = question.healthType?.let(HealthRecordTypes.all::getValue)
            val canAnswer = needed == null || HealthAccess.of(health.chosen, health.held).canRead(needed)
            return if (canAnswer) SignInOffer(AbilityId.HEALTH, details = listHealthNouns(health)) else null
        }

        private fun listHealthNouns(health: GrantFacts.HealthFacts): List<String> =
            HealthChoice.listUsable(health.chosen, health.held).mapNotNull(HealthRecordTypes::findNounByPermission).distinct().sorted()
    }
}

internal fun findPendingQuestion(app: BrokerApp): FirstQuestion? =
    app.prefs.firstQuestion.takeIf { app.auth.connections().isEmpty() }
