package app.receptor.uikit.theme

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import app.receptor.uikit.R

object Glyphs {
    val eye = R.drawable.ic_visibility
    val hand = R.drawable.ic_back_hand
    val upRight = R.drawable.ic_arrow_outward
    val question = R.drawable.ic_help
    val barred = R.drawable.ic_block
    val prompt = R.drawable.ic_terminal
    val person = R.drawable.ic_person
    val fingerprint = R.drawable.ic_fingerprint
    val warning = R.drawable.ic_warning
    val tick = R.drawable.ic_check
    val dropDown = R.drawable.ic_arrow_drop_down
    val back = R.drawable.ic_arrow_back
    val previous = R.drawable.ic_chevron_left
    val next = R.drawable.ic_chevron_right
    val copy = R.drawable.ic_content_copy
    val share = R.drawable.ic_share
    val edit = R.drawable.ic_edit
    val settings = R.drawable.ic_settings
    val lock = R.drawable.ic_lock
    val plus = R.drawable.ic_add
    val more = R.drawable.ic_more_vert
    val mark = R.drawable.ic_mark
    val file = R.drawable.ic_draft
    val photo = R.drawable.ic_image
    val link = R.drawable.ic_link
    val calendar = R.drawable.ic_calendar_month
    val home = R.drawable.ic_home
    val switch = R.drawable.ic_toggle_on
    val history = R.drawable.ic_history
    val homeFilled = R.drawable.ic_home_filled
    val switchFilled = R.drawable.ic_toggle_on_filled
    val historyBold = R.drawable.ic_history_bold
}

@Composable
fun Icon(
    @DrawableRes id: Int,
    tint: Color = ReceptorTheme.colors.text,
    size: Dp = Dimens.icon,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
) {
    androidx.compose.material3.Icon(
        painter = painterResource(id),
        contentDescription = contentDescription,
        tint = tint,
        modifier = modifier.size(size),
    )
}
