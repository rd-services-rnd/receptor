package app.receptor.broker

import android.Manifest
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.abilities.GrantFacts
import receptor.core.features.Feature
import receptor.core.features.Features

object GrantFactsFixtures {
    val reportedNothing = GrantFacts.ShellFacts.Reported(hasMedia = false, hasAudio = false, hasAllFiles = false)
    val reportedEverything = GrantFacts.ShellFacts.Reported(hasMedia = true, hasAudio = true, hasAllFiles = true)

    const val healthSteps = "android.permission.health.READ_STEPS"
    const val healthSleep = "android.permission.health.READ_SLEEP"

    val healthUnchosen = GrantFacts.HealthFacts(isAvailable = true, chosen = emptySet(), held = emptySet())
    val healthAllowed = GrantFacts.HealthFacts(isAvailable = true, chosen = setOf(healthSteps), held = setOf(healthSteps))
    val healthMissing = GrantFacts.HealthFacts(isAvailable = false, chosen = emptySet(), held = emptySet())

    val withCode = Features(setOf(Feature.CODE))

    val nothingGranted = facts()

    fun facts(
        shell: GrantFacts.ShellFacts = GrantFacts.ShellFacts.NoReportYet,
        health: GrantFacts.HealthFacts = healthUnchosen,
        specialAccessOn: Set<Abilities.Special> = emptySet(),
        permissionsHeld: Set<String> = emptySet(),
        sdkLevel: Int = 35,
        features: Features = withCode,
    ) = GrantFacts(shell, health, specialAccessOn, permissionsHeld, sdkLevel, features)

    val locationPermissions = setOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
    val phonePermissions = setOf(Manifest.permission.READ_PHONE_STATE, Manifest.permission.CALL_PHONE, Manifest.permission.ANSWER_PHONE_CALLS)
}
