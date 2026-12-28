package app.receptor.broker.ui.screens.settings

import androidx.annotation.StringRes
import app.receptor.broker.R
import receptor.core.update.InstallSource

internal data class InstallSourceText(@StringRes val manual: Int, @StringRes val openPage: Int, @StringRes val ifUpdateBreaks: Int)

internal fun InstallSource.toText(): InstallSourceText = when (this) {
    InstallSource.RECEPTOR_SH -> InstallSourceText(R.string.settings_updates_manual, R.string.settings_open_install_page, R.string.settings_if_update_breaks)
    InstallSource.GOOGLE_PLAY -> InstallSourceText(R.string.settings_updates_manual_play, R.string.settings_open_install_page_play, R.string.settings_if_update_breaks_play)
}
