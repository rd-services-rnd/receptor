package app.receptor.broker.ui.screens.agent

import androidx.annotation.StringRes
import app.receptor.broker.R
import app.receptor.uikit.page.BannerAction
import receptor.core.auth.Connection
import receptor.core.auth.ConnectionKind

internal enum class EndedAccess(
    @StringRes val text: Int,
    @StringRes val action: Int,
    @StringRes val line: Int,
    @StringRes val check: Int,
    @StringRes val row: Int,
    @StringRes val rowWithMode: Int,
) {
    SIGN_IN(
        text = R.string.agent_signed_out_text,
        action = R.string.agent_reconnect,
        line = R.string.connections_line_signed_out,
        check = R.string.settings_check_agent_signed_out,
        row = R.string.connections_signed_out,
        rowWithMode = R.string.connections_signed_out_mode,
    ),
    ACCESS_KEY(
        text = R.string.key_ended,
        action = R.string.key_create,
        line = R.string.connections_line_key_ended,
        check = R.string.settings_check_key_ended,
        row = R.string.connections_key_ended,
        rowWithMode = R.string.connections_key_ended_mode,
    ),
    ;

    fun buildActions(renew: () -> Unit, disconnect: () -> Unit, getText: (Int, List<Any>) -> String): List<BannerAction> = listOfNotNull(
        BannerAction(getText(action, emptyList()), renew),
        BannerAction(getText(R.string.common_disconnect, emptyList()), disconnect).takeIf { this == ACCESS_KEY },
    )

    companion object {
        fun toEndedAccess(connection: Connection): EndedAccess = if (connection.kind is ConnectionKind.Key) ACCESS_KEY else SIGN_IN
    }
}
