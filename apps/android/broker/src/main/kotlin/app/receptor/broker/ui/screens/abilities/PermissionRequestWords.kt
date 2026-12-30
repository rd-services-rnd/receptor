package app.receptor.broker.ui.screens.abilities

import app.receptor.broker.R
import app.receptor.broker.abilities.Abilities
import receptor.core.abilities.AbilityId
import receptor.core.toAndList

internal fun toRequestTitle(agent: String, abilities: List<Abilities.Ability>, getText: (Int, List<Any>) -> String): String =
    if (abilities.singleOrNull()?.id == AbilityId.USAGE) getText(R.string.abilities_request_usage, listOf(agent))
    else getText(R.string.abilities_request_title, listOf(agent, abilities.map { getText(it.title, emptyList()) }.toAndList()))
