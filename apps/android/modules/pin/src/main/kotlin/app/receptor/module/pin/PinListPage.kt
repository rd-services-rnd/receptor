package app.receptor.module.pin

import app.receptor.uikit.R as KitR
import app.receptor.uikit.page.WorkingRow
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import app.receptor.uikit.page.AppIcon
import app.receptor.uikit.page.Banner
import app.receptor.uikit.page.BannerTone
import app.receptor.uikit.page.Group
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.page.Page
import app.receptor.uikit.page.Para
import app.receptor.uikit.page.SectionLabel
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.Glyphs
import app.receptor.uikit.touch.CoveredTouchNotice
import app.receptor.uikit.touch.CoveredTouches
import receptor.core.modules.pin.PinLimits
import receptor.core.modules.pin.PinTarget

@Composable
internal fun PinListPage(list: PinList?, change: PinChange?, touches: CoveredTouches, onUp: (() -> Unit)?, onOpen: (PinRoute) -> Unit) {
    Page(stringResource(R.string.pin_page_title), onUp) {
        CoveredTouchNotice(touches)
        if (change != null) ChangeNotice(change)
        Para(stringResource(R.string.pin_lead), quiet = true)
        if (list == null) WorkingRow(stringResource(KitR.string.apps_finding), Modifier.padding(top = Dimens.section)) else SavedPins(list, onOpen)
    }
}

@Composable
private fun SavedPins(list: PinList, onOpen: (PinRoute) -> Unit) {
    val lockScreen = stringResource(R.string.lock_screen)
    SectionLabel(stringResource(R.string.phone_heading))
    Group {
        item {
            ListRow(
                lockScreen,
                subtitle = toLockScreenText(list.lockScreen),
                icon = Glyphs.lock,
                enabled = list.hasRoom || list.lockScreen != SavedPinState.None,
            ) { onOpen(PinRoute.SetPin(PinTarget.LOCK_SCREEN, lockScreen)) }
        }
    }
    Para(stringResource(R.string.lock_screen_switch), quiet = true, top = Dimens.labelGap)
    SectionLabel(stringResource(R.string.apps_heading))
    Group {
        list.apps.forEach { row ->
            item {
                ListRow(
                    row.name,
                    leading = { AppIcon(row.target, PinLog::recordFailure) },
                    subtitle = toAppPinText(row),
                    onClick = { onOpen(PinRoute.SetPin(row.target, row.name)) },
                )
            }
        }
        item {
            ListRow(stringResource(R.string.add_app_pin), icon = Glyphs.plus, enabled = list.hasRoom) {
                onOpen(PinRoute.ChooseApp)
            }
        }
    }
    if (!list.hasRoom) Para(stringResource(R.string.pin_limit_reached, PinLimits.MAX_SAVED_PINS), quiet = true, top = Dimens.labelGap)
}

@Composable
private fun toLockScreenText(state: SavedPinState): String = stringResource(
    when (state) {
        SavedPinState.None -> R.string.pin_missing
        is SavedPinState.Saved -> R.string.pin_saved
        SavedPinState.Unreadable -> R.string.pin_unreadable
    },
)

@Composable
private fun toAppPinText(row: AppPinRow): String = when (val state = row.state) {
    SavedPinState.None -> stringResource(R.string.pin_missing)
    SavedPinState.Unreadable -> stringResource(R.string.pin_unreadable)
    is SavedPinState.Saved -> {
        val policy = stringResource(if (state.record.shouldAsk(row.target)) R.string.asks_each_time else R.string.any_time)
        if (state.record.label == row.name) policy else stringResource(R.string.label_and_policy, state.record.label, policy)
    }
}

@Composable
private fun ChangeNotice(change: PinChange) {
    Banner(
        stringResource(change.text),
        Modifier.padding(top = Dimens.labelGap, bottom = Dimens.itemGap).semantics { liveRegion = LiveRegionMode.Polite },
        tone = BannerTone.Info,
        icon = Glyphs.tick,
    )
}
