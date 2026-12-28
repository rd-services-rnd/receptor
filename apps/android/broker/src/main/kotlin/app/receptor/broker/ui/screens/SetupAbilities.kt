package app.receptor.broker.ui.screens

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.R
import receptor.core.abilities.AbilityId
import receptor.core.features.Features

internal enum class SetupAbility(val id: AbilityId, @StringRes val subtitle: Int? = null) {
    NOTIFICATIONS(AbilityId.NOTIFICATIONS, R.string.setup_share_notifications),
    SCREEN(AbilityId.SCREEN, R.string.setup_share_screen),
    MESSAGES(AbilityId.MESSAGES),
    CONTACTS(AbilityId.CONTACTS, R.string.setup_share_contacts),
    FILES(AbilityId.FILES),
    LOCATION(AbilityId.LOCATION),
    HEALTH(AbilityId.HEALTH, R.string.setup_share_health),
    USAGE(AbilityId.USAGE, R.string.setup_share_usage),
    SENSORS(AbilityId.SENSORS, R.string.setup_share_sensors),
    AGENT_NOTIFICATIONS(AbilityId.AGENT_NOTIFICATIONS, R.string.agent_messages_line),
    CAMERA(AbilityId.CAMERA, R.string.camera_line),
    PLAYBACK(AbilityId.PLAYBACK, R.string.playback_line);

    companion object {
        private val more = setOf(HEALTH, USAGE, SENSORS, AGENT_NOTIFICATIONS, CAMERA, PLAYBACK)

        fun get(id: AbilityId): SetupAbility = entries.first { it.id == id }

        fun listShown(features: Features, showsMore: Boolean, shared: Set<AbilityId> = emptySet()): List<Abilities.Ability> =
            Abilities.toOwnerOrder(entries.filter { showsMore || it !in more || it.id in shared }.mapNotNull { Abilities.find(it.id, features) })

        fun hasHidden(showsMore: Boolean, shared: Set<AbilityId> = emptySet()): Boolean =
            !showsMore && more.any { it.id !in shared }
    }
}

internal fun listSharedAbilities(features: Features, ids: Set<AbilityId>): List<Abilities.Ability> =
    Abilities.listOwnerOrder(features).filter { it.id in ids }

@Composable
internal fun toSharedAbilityNames(features: Features, ids: Set<AbilityId>): String = listSharedAbilities(features, ids)
    .map { stringResource(it.title) }.joinToString(", ")
