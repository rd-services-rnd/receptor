package app.receptor.broker.ui.screens.activity

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.receptor.broker.R
import app.receptor.broker.ui.clock
import app.receptor.broker.ui.clockOnDay
import app.receptor.broker.ui.dayWord
import app.receptor.broker.ui.getStringWithArgs
import app.receptor.uikit.control.OutlinedButton
import app.receptor.uikit.control.TonalButton
import app.receptor.uikit.page.CodeBlock
import app.receptor.uikit.page.Group
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.page.SectionLabel
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.Glyphs
import app.receptor.uikit.theme.ReceptorTheme
import receptor.core.activity.ActivityLink
import receptor.core.activity.ActivityLinkState
import receptor.core.activity.LinkEnd
import receptor.core.activity.LinkEndCause
import receptor.core.changes.ItemText
import receptor.core.files.LinkKind

@Composable
internal fun ActivityLinkCard(
    link: ActivityLink,
    state: ActivityLinkState,
    isSharedVersionGone: Boolean,
    shownUrl: String?,
    @StringRes problem: Int?,
    onShow: () -> Unit,
    onCopy: (String) -> Unit,
    onEnd: () -> Unit,
) {
    val context = LocalContext.current
    val isWorking = state == ActivityLinkState.Working
    val isBroken = isWorking && isSharedVersionGone && link.kind == LinkKind.Known.SHARE
    Column(Modifier.fillMaxWidth()) {
        SectionLabel(stringResource(R.string.activity_link))
        Column(verticalArrangement = Arrangement.spacedBy(Dimens.labelGap)) {
            Group {
                item {
                    ListRow(
                        if (isBroken) stringResource(R.string.activity_link_broken) else toTitle(context, link, state),
                        subtitle = if (isWorking && !isBroken) toLimits(context, link) else null, icon = Glyphs.link,
                    )
                }
            }
            if (isWorking) {
                shownUrl?.takeUnless { isBroken }?.let { CodeBlock(it) }
                LinkButtons(canShow = link.device == null && !isBroken, shownUrl.takeUnless { isBroken }, onShow, onCopy, onEnd)
            }
            problem?.let { Text(stringResource(it), style = ReceptorTheme.type.small, color = ReceptorTheme.colors.danger) }
        }
    }
}

@Composable
private fun LinkButtons(canShow: Boolean, shownUrl: String?, onShow: () -> Unit, onCopy: (String) -> Unit, onEnd: () -> Unit) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Dimens.labelGap), verticalArrangement = Arrangement.spacedBy(Dimens.labelGap)) {
        when {
            shownUrl != null -> TonalButton(stringResource(R.string.activity_link_copy), { onCopy(shownUrl) }, icon = Glyphs.copy)
            canShow -> TonalButton(stringResource(R.string.activity_link_show), onShow)
        }
        OutlinedButton(stringResource(R.string.activity_link_end), onEnd)
    }

private fun toTitle(context: Context, link: ActivityLink, state: ActivityLinkState): String = when (state) {
    ActivityLinkState.Working -> context.getString(R.string.activity_link_works_until, clockOnDay(context, link.expiresAtMs))
    ActivityLinkState.Expired -> context.getString(R.string.activity_link_expired, toMoment(context, link.expiresAtMs))
    is ActivityLinkState.Ended -> context.getString(toEndText(state.end), toMoment(context, state.end.atMs))
}

private fun toMoment(context: Context, atMs: Long): String =
    context.getString(R.string.activity_link_moment, dayWord(atMs, context::getStringWithArgs), clock(context, atMs))

@StringRes
private fun toEndText(end: LinkEnd): Int = when (end.cause) {
    LinkEndCause.USED -> R.string.activity_link_used
    LinkEndCause.OWNER -> R.string.activity_link_ended_by_owner
    LinkEndCause.AGENT, LinkEndCause.ACCESS -> R.string.activity_link_ended
}

private fun toLimits(context: Context, link: ActivityLink): String {
    val isUpload = link.kind == LinkKind.Known.UPLOAD
    val uses = when {
        link.isOnce -> if (isUpload) R.string.activity_link_one_upload else R.string.activity_link_one_download
        else -> if (isUpload) R.string.activity_link_many_uploads else R.string.activity_link_many_downloads
    }
    return listOfNotNull(
        context.getString(uses),
        link.device?.let { context.getString(R.string.activity_link_only_for, ItemText.toShownLine(it)) },
    ).joinToString("\n")
}
