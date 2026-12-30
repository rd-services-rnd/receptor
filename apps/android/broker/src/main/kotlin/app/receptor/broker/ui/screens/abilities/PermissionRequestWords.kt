package app.receptor.broker.ui.screens.abilities

import app.receptor.broker.R
import app.receptor.broker.abilities.Abilities
import receptor.core.abilities.AbilityId
import receptor.core.toAndList

internal fun toRequestTitle(agent: String, abilities: List<Abilities.Ability>, getText: (Int, List<Any>) -> String): String =
    if (abilities.isScreenTimeOnly()) getText(R.string.abilities_request_usage, listOf(agent))
    else getText(R.string.abilities_request_title, listOf(agent, abilities.toNames(getText).toAndList()))

internal fun toAndroidAccessTitle(abilities: List<Abilities.Ability>, canChange: Boolean, getText: (Int, List<Any>) -> String): String {
    if (abilities.isScreenTimeOnly()) return getText(R.string.setup_usage_title, emptyList())
    val readOnly = abilities.singleOrNull()?.takeIf { !canChange && it.acts == null }
    return if (readOnly != null) getText(R.string.abilities_request_let_do, listOf(getText(readOnly.shares, emptyList())))
    else getText(R.string.abilities_request_let_use, listOf(abilities.toNames(getText).toAndList()))
}

internal fun toShareTitle(agent: String, abilities: List<Abilities.Ability>, getText: (Int, List<Any>) -> String): String {
    val names = if (abilities.isScreenTimeOnly()) listOf(getText(R.string.approval_screen_time, emptyList())) else abilities.toNames(getText)
    return getText(R.string.abilities_request_share_title, listOf(names.map { it.replaceFirstChar(Char::lowercase) }.toAndList(), agent))
}

private fun List<Abilities.Ability>.isScreenTimeOnly(): Boolean = singleOrNull()?.id == AbilityId.USAGE

private fun List<Abilities.Ability>.toNames(getText: (Int, List<Any>) -> String): List<String> = map { getText(it.title, emptyList()) }
