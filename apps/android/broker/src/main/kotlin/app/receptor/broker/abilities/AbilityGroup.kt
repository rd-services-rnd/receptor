package app.receptor.broker.abilities

import androidx.annotation.StringRes
import app.receptor.broker.R
import receptor.core.abilities.AbilityId

enum class AbilityGroup(@StringRes val title: Int, val ids: List<AbilityId>) {
    APPS_AND_MESSAGES(R.string.abilities_group_apps, listOf(AbilityId.NOTIFICATIONS, AbilityId.SCREEN, AbilityId.MESSAGES)),
    PERSONAL_DATA(
        R.string.abilities_group_personal,
        listOf(AbilityId.CONTACTS, AbilityId.FILES, AbilityId.LOCATION, AbilityId.HEALTH, AbilityId.USAGE, AbilityId.SENSORS),
    ),
    OTHER(R.string.abilities_group_other, listOf(AbilityId.AGENT_NOTIFICATIONS, AbilityId.CAMERA, AbilityId.PLAYBACK)),
    ;

    companion object {
        fun get(id: AbilityId): AbilityGroup = entries.first { id in it.ids }
    }
}
