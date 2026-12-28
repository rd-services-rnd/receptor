package app.receptor.broker.ui.screens

import androidx.compose.runtime.saveable.Saver
import app.receptor.broker.abilities.Abilities
import receptor.core.abilities.AbilityId
import receptor.core.abilities.AbilityStatus
import receptor.core.abilities.GrantWalk

internal enum class SetupFlow {
    PHONE, SHARE, ACCESS, CONNECT;

    fun next(hasPendingAccess: Boolean): SetupFlow = when (this) {
        PHONE -> SHARE
        SHARE -> if (hasPendingAccess) ACCESS else CONNECT
        ACCESS, CONNECT -> CONNECT
    }

    fun previous(): SetupFlow = when (this) {
        PHONE, SHARE -> PHONE
        ACCESS, CONNECT -> SHARE
    }

    enum class ShareButton { TURN_ON, CONTINUE, CONTINUE_WITHOUT_SHARING }

    companion object {
        val saver = Saver<SetupFlow, String>(save = { it.name }, restore = { name -> entries.find { it.name == name } ?: PHONE })

        val recommended = setOf(AbilityId.NOTIFICATIONS, AbilityId.CONTACTS)

        fun isRecommendedOffered(shared: Set<AbilityId>): Boolean = !shared.containsAll(recommended)

        fun toShareButton(toEnable: Set<AbilityId>, shared: Set<AbilityId>): ShareButton = when {
            toEnable.isNotEmpty() -> ShareButton.TURN_ON
            shared.isNotEmpty() -> ShareButton.CONTINUE
            else -> ShareButton.CONTINUE_WITHOUT_SHARING
        }

        fun hasPendingAccess(statuses: List<AbilityStatus>): Boolean = !GrantWalk.isAllSet(statuses)

        fun toBannerTitle(stepsLeft: Int, getFinish: () -> String, getCounted: (Int) -> String): String =
            if (stepsLeft == 0) getFinish() else getCounted(stepsLeft)

        fun selectRecommended(selected: Set<AbilityId>, isSelected: Boolean): Set<AbilityId> =
            if (isSelected) selected - recommended else selected + recommended

        fun listSelectable(abilities: List<Abilities.Ability>, shared: Set<AbilityId>, available: Set<AbilityId>): Set<AbilityId> =
            abilities.filterNot(Abilities::comesFromAddOn).map { it.id }.toSet().intersect(available) - shared

        fun toEnable(selected: Set<AbilityId>, shared: Set<AbilityId>, available: Set<AbilityId>): Set<AbilityId> =
            (selected - shared).intersect(available)

        fun <T> toSkip(incomplete: Set<T>, skipped: Set<T>): Set<T> = incomplete - skipped
    }
}
