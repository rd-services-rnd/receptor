package app.receptor.broker.abilities

import receptor.core.abilities.HealthChoice
import receptor.core.features.Features

data class GrantFacts(
    val shell: ShellFacts,
    val health: HealthFacts,
    val specialAccessOn: Set<Abilities.Special>,
    val permissionsHeld: Set<String>,
    val sdkLevel: Int,
    val features: Features,
    val texts: TextsFacts = TextsFacts(emptySet()),
) {
    val isShellInstalled: Boolean get() = shell != ShellFacts.NotInstalled

    sealed interface ShellFacts {
        data object NotInstalled : ShellFacts
        data object NoReportYet : ShellFacts
        data class Reported(val hasMedia: Boolean, val hasAudio: Boolean, val hasAllFiles: Boolean) : ShellFacts
    }

    data class TextsFacts(val permissionsHeld: Set<String>)

    data class HealthFacts(val isAvailable: Boolean, val chosen: Set<String>, val held: Set<String>) {
        val hasAccess: Boolean get() = HealthChoice.hasAccess(chosen, held)
    }
}
