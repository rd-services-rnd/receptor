package app.receptor.broker.prompts

import app.receptor.broker.GrantFactsFixtures
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.abilities.GrantFacts
import receptor.core.abilities.AbilityId
import receptor.core.features.Features
import receptor.core.shared.PhotoSearchCoverage
import receptor.core.shared.PhotoSearchSettings
import receptor.core.shared.PhotoSearchState

internal class PretendSetup(
    val name: String,
    val on: Set<AbilityId> = emptySet(),
    val photoSearch: PhotoSearchState = PhotoSearchState(),
    val coverage: PhotoSearchCoverage = PhotoSearchCoverage(TOTAL_PHOTOS, TOTAL_PHOTOS),
    val declined: Set<AbilityId> = emptySet(),
    val sharesPhotos: Boolean = true,
) {
    val facts: GrantFacts = GrantFactsFixtures.facts(
        shell = GrantFacts.ShellFacts.NotInstalled,
        health = if (AbilityId.HEALTH in on) GrantFactsFixtures.healthAllowed else GrantFactsFixtures.healthUnchosen,
        specialAccessOn = if (AbilityId.USAGE in on) setOf(Abilities.Special.USAGE) else emptySet(),
        features = Features.BASE,
    )

    companion object {
        const val SEARCHED_PHOTOS = 123
        const val TOTAL_PHOTOS = 456
        private val withSubjects = PhotoSearchState(PhotoSearchSettings(isSubjectOn = true))

        val all = listOf(
            PretendSetup("nothing_on"),
            PretendSetup("usage_declined", declined = setOf(AbilityId.USAGE)),
            PretendSetup("photos_on", setOf(AbilityId.FILES)),
            PretendSetup("nothing_shared", setOf(AbilityId.FILES), coverage = PhotoSearchCoverage(0, 0), sharesPhotos = false),
            PretendSetup("photos_partly_searched", setOf(AbilityId.FILES), withSubjects, PhotoSearchCoverage(SEARCHED_PHOTOS, TOTAL_PHOTOS)),
            PretendSetup("photos_all_searched", setOf(AbilityId.FILES), withSubjects),
            PretendSetup("steps_on", setOf(AbilityId.HEALTH)),
            PretendSetup("usage_on", setOf(AbilityId.USAGE)),
        )
    }
}
