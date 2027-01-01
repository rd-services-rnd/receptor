package app.receptor.broker.approval

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.receptor.broker.R
import app.receptor.broker.ui.clock
import app.receptor.broker.ui.date
import app.receptor.broker.ui.isToday
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Para
import app.receptor.uikit.theme.Dimens
import receptor.core.agents.ConnectedPhone
import receptor.core.agents.PhoneAddition
import java.time.LocalDate

internal fun PhoneAddition.toTitle(getText: (Int, List<Any>) -> String): String {
    val phone = replaces ?: return getText(R.string.approval_add_phone, emptyList())
    return if (phone.mayBeReplaced) getText(R.string.approval_replace_old, emptyList()) else getText(R.string.approval_replace_phone, listOf(phone.label))
}

@Composable
internal fun PhoneAddition.toYes(): String = stringResource(if (replaces == null) R.string.approval_add else R.string.approval_replace)

@Composable
internal fun AdditionDetail(addition: PhoneAddition) {
    val phone = addition.replaces ?: return
    Para("${phone.label} · ${toLastSeen(LocalContext.current, phone)}", quiet = true)
    Para(stringResource(R.string.approval_replace_effect, addition.agentName, phone.label), top = Dimens.labelGap)
    Gap(Dimens.inset)
}

internal val LocalPhoneDate = staticCompositionLocalOf<LocalDate?> { null }

@Composable
internal fun toLastSeen(context: Context, phone: ConnectedPhone): String {
    val at = phone.lastSeenAtMs ?: return context.getString(R.string.agent_phones_last_seen_unknown)
    val today = LocalPhoneDate.current ?: LocalDate.now()
    val day = if (isToday(at, today)) context.getString(R.string.common_today) else date(at, today)
    return context.getString(R.string.agent_phones_last_seen, day, clock(context, at))
}
