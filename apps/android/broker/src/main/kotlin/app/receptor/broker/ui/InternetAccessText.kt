package app.receptor.broker.ui

import androidx.annotation.StringRes
import app.receptor.broker.R
import receptor.core.policy.InternetAccess

@StringRes
internal fun toInternetLabel(access: InternetAccess): Int = when (access) {
    InternetAccess.OFF -> R.string.common_off
    InternetAccess.ALLOWED_SITES -> R.string.sandbox_allowed_sites
    InternetAccess.ANY_SITE -> R.string.sandbox_any_site
}

internal fun toInternetValue(access: InternetAccess, allowedSiteCount: Int, getText: (Int, List<Any>) -> String): String = when (access) {
    InternetAccess.ALLOWED_SITES -> getText(R.string.sandbox_allowed_sites_count, listOf(allowedSiteCount))
    InternetAccess.OFF, InternetAccess.ANY_SITE -> getText(toInternetLabel(access), emptyList())
}
