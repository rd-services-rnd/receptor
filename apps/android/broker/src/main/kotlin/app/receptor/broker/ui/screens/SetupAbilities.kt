package app.receptor.broker.ui.screens

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.R
import receptor.core.abilities.AbilityId
import receptor.core.features.Features

private val setupLines = mapOf(
    AbilityId.NOTIFICATIONS to R.string.setup_share_notifications,
    AbilityId.SCREEN to R.string.setup_share_screen,
    AbilityId.CONTACTS to R.string.setup_share_contacts,
    AbilityId.HEALTH to R.string.setup_share_health,
    AbilityId.USAGE to R.string.setup_share_usage,
    AbilityId.SENSORS to R.string.setup_share_sensors,
    AbilityId.AGENT_NOTIFICATIONS to R.string.agent_messages_line,
    AbilityId.CAMERA to R.string.camera_line,
    AbilityId.PLAYBACK to R.string.playback_line,
)

@StringRes
internal fun toSetupLine(ability: Abilities.Ability): Int = setupLines[ability.id] ?: ability.line

internal fun listSharedAbilities(features: Features, ids: Set<AbilityId>): List<Abilities.Ability> =
    Abilities.listOwnerOrder(features).filter { it.id in ids }

@Composable
internal fun toSharedAbilityNames(features: Features, ids: Set<AbilityId>): String = listSharedAbilities(features, ids)
    .map { stringResource(it.title) }.joinToString(", ")
