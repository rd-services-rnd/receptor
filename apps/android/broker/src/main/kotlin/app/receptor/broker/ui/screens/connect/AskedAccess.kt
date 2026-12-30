package app.receptor.broker.ui.screens.connect

import androidx.annotation.StringRes
import androidx.health.connect.client.permission.HealthPermission
import app.receptor.broker.R
import app.receptor.broker.health.HealthRecordTypes
import receptor.core.abilities.GrantKind
import receptor.core.abilities.GrantStep
import receptor.core.connect.FirstQuestion

internal enum class AskedAccess(
    val kind: GrantKind,
    @StringRes val title: Int,
    @StringRes val scope: Int,
    val icon: Int,
    @StringRes val disclosure: Int,
    val alsoTold: List<Int>,
    @StringRes val separately: Int?,
    @StringRes val how: Int,
    @StringRes val agree: Int,
    @StringRes val off: Int,
    @StringRes val offHow: Int,
    @StringRes val open: Int,
    @StringRes val without: Int,
) {
    STEPS(
        GrantKind.HEALTH_CONNECT, R.string.setup_health_title, R.string.setup_health_scope, R.drawable.ic_favorite,
        R.string.setup_health_disclosure, listOf(R.string.privacy_health_use), separately = null, R.string.setup_health_how, R.string.setup_health_agree,
        R.string.setup_health_off, R.string.setup_health_off_how, R.string.setup_health_open, R.string.setup_health_without,
    ),
    SCREEN_TIME(
        GrantKind.USAGE_ACCESS, R.string.setup_usage_title, R.string.abilities_usage_title, R.drawable.ic_bar_chart,
        R.string.setup_usage_disclosure, emptyList(), R.string.abilities_request_separately, R.string.setup_usage_how, R.string.setup_usage_agree,
        R.string.setup_usage_off, R.string.setup_usage_how, R.string.setup_access_settings, R.string.setup_usage_without,
    ),
    ;

    fun toStep(question: FirstQuestion): GrantStep =
        GrantStep(kind, listOfNotNull(question.healthType?.let { HealthPermission.getReadPermission(HealthRecordTypes.all.getValue(it)) }))
}
