package app.receptor.uikit.page

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.ShortNavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.WideNavigationRail
import androidx.compose.material3.WideNavigationRailDefaults
import androidx.compose.material3.WideNavigationRailItem
import androidx.compose.material3.WideNavigationRailItemDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.Icon
import app.receptor.uikit.theme.ReceptorTheme

data class MainNavigationItem(val label: String, val icon: Int, val selectedIcon: Int, val isSelected: Boolean) {
    internal val shownIcon: Int get() = if (isSelected) selectedIcon else icon
}

@Composable
fun MainNavigation(items: List<MainNavigationItem>, onSelect: (Int) -> Unit) =
    MainNavigationLayout(items, onSelect, Modifier) {}

@Composable
fun PageWithMainNavigationPicture(items: List<MainNavigationItem>, page: @Composable () -> Unit) =
    MainNavigationLayout(items, {}, Modifier.clearAndSetSemantics {}.focusProperties { canFocus = false }, page)

@Composable
private fun MainNavigationLayout(items: List<MainNavigationItem>, onSelect: (Int) -> Unit, bar: Modifier, page: @Composable () -> Unit) {
    val insets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
    if (hasSideRail()) {
        val railInsets = insets.only(WindowInsetsSides.Vertical + WindowInsetsSides.Start)
        Row(Modifier.fillMaxSize()) {
            SideRail(items, onSelect, bar, railInsets)
            Box(Modifier.weight(1f).fillMaxHeight().consumeWindowInsets(railInsets.only(WindowInsetsSides.Start))) { page() }
        }
    } else {
        val barInsets = insets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth().consumeWindowInsets(barInsets.only(WindowInsetsSides.Bottom))) { page() }
            BottomBar(items, onSelect, bar, barInsets)
        }
    }
}

@Composable
private fun BottomBar(items: List<MainNavigationItem>, onSelect: (Int) -> Unit, modifier: Modifier, insets: WindowInsets) =
    ShortNavigationBar(modifier, containerColor = ReceptorTheme.colors.bar, windowInsets = insets) {
        items.forEachIndexed { index, item ->
            ShortNavigationBarItem(
                selected = item.isSelected,
                onClick = { onSelect(index) },
                icon = { Icon(item.shownIcon, tint = LocalContentColor.current) },
                label = { Text(item.label) },
                colors = ShortNavigationBarItemDefaults.colors(selectedTextColorTopIconPosition = ReceptorTheme.colors.text),
            )
        }
    }

@Composable
private fun SideRail(items: List<MainNavigationItem>, onSelect: (Int) -> Unit, modifier: Modifier, insets: WindowInsets) =
    WideNavigationRail(
        modifier,
        colors = WideNavigationRailDefaults.colors(containerColor = ReceptorTheme.colors.bar),
        windowInsets = insets,
    ) {
        items.forEachIndexed { index, item ->
            WideNavigationRailItem(
                selected = item.isSelected,
                onClick = { onSelect(index) },
                icon = { Icon(item.shownIcon, tint = LocalContentColor.current) },
                label = { Text(item.label) },
                railExpanded = false,
                colors = WideNavigationRailItemDefaults.colors(selectedTextColorTopIconPosition = ReceptorTheme.colors.text),
            )
        }
    }

@Composable
private fun hasSideRail(): Boolean =
    hasSideRail(with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() })

internal fun hasSideRail(windowWidth: Dp): Boolean = windowWidth >= Dimens.sideRailMinWidth
