package app.receptor.uikit.sheet

import app.receptor.uikit.page.LocalRowPlace
import app.receptor.uikit.page.RowPlace
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.ReceptorShapes
import app.receptor.uikit.theme.ReceptorTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetValue
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
private fun SheetHandleWithoutMaterialTooltip() {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Box(Modifier.padding(top = 12.dp, bottom = 8.dp).size(32.dp, 4.dp).background(ReceptorTheme.colors.edge, CircleShape))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
internal val fullHeightOnly = setOf(SheetValue.Hidden, SheetValue.Expanded)

@OptIn(ExperimentalMaterial3Api::class)
internal fun canSheetSettleAt(value: SheetValue, isDismissible: Boolean): Boolean = isDismissible || value != SheetValue.Hidden

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Sheet(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    securePolicy: SecureFlagPolicy = SecureFlagPolicy.Inherit,
    isDismissible: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val isDismissibleNow by rememberUpdatedState(isDismissible)
    val canSettleAt = remember { { value: SheetValue -> canSheetSettleAt(value, isDismissibleNow) } }
    val state = rememberBottomSheetState(SheetValue.Hidden, fullHeightOnly, confirmValueChange = canSettleAt)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = modifier,
        sheetState = state,
        shape = ReceptorShapes.sheet,
        containerColor = ReceptorTheme.colors.sheet,
        dragHandle = null,
        properties = ModalBottomSheetProperties(securePolicy = securePolicy),
    ) {
        SheetHandleWithoutMaterialTooltip()
        CompositionLocalProvider(LocalRowPlace provides RowPlace.OnItsOwn) {
            Column(Modifier.fillMaxWidth().imePadding().padding(start = Dimens.margin, end = Dimens.margin, bottom = Dimens.margin), content = content)
        }
    }
}
