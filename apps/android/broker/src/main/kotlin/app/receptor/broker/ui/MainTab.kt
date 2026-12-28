package app.receptor.broker.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.receptor.broker.R
import app.receptor.uikit.page.MainNavigationItem
import app.receptor.uikit.theme.Glyphs

internal enum class MainTab(val route: Route, @param:StringRes val label: Int, @param:DrawableRes val icon: Int, @param:DrawableRes val selectedIcon: Int) {
    HOME(Route.Home, R.string.common_home, Glyphs.home, Glyphs.homeFilled),
    ABILITIES(Route.Abilities, R.string.common_abilities, Glyphs.switch, Glyphs.switchFilled),
    ACTIVITY(Route.Activity(), R.string.home_activity, Glyphs.history, Glyphs.historyBold);

    companion object {
        private const val DEEPEST_TAB = 1

        fun find(route: Route, depth: Int): MainTab? = entries.firstOrNull { it.route == route && depth <= DEEPEST_TAB }
    }
}

@Composable
internal fun MainTab.toItems(): List<MainNavigationItem> =
    MainTab.entries.map { MainNavigationItem(stringResource(it.label), it.icon, it.selectedIcon, isSelected = it == this) }
