package app.receptor.broker.apps

import androidx.annotation.StringRes
import app.receptor.broker.R
import receptor.core.audit.AppRemoval

internal class AppRemovalText(@StringRes val button: Int, @StringRes val line: Int)

internal fun AppRemoval.toText(): AppRemovalText = when (this) {
    AppRemoval.OFF_ALLOWED_LIST -> AppRemovalText(R.string.abilities_take_off_list, R.string.feed_took_off_list)
    AppRemoval.ASK_AGAIN -> AppRemovalText(R.string.abilities_ask_again, R.string.feed_set_to_ask_again)
}
