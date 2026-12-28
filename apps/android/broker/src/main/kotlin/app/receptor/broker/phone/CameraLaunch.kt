package app.receptor.broker.phone

import app.receptor.broker.BrokerLog
import receptor.core.cli.CommandFailure
import receptor.core.cli.Reason
import receptor.core.cli.Reasons
import receptor.core.modules.screen.ScreenCall
import receptor.core.modules.screen.ScreenRequest
import receptor.core.modules.screen.ScreenReply

internal object CameraLaunch {
    fun canUseScreen(shared: Boolean, accessible: Boolean) =
        shared && accessible

    suspend fun open(
        foreground: Boolean,
        canUseScreen: () -> Boolean,
        direct: () -> Unit,
        throughScreen: suspend (ScreenCall<ScreenRequest.Empty, ScreenReply.Empty>, ScreenRequest.Empty) -> Unit,
    ) {
        if (foreground) return direct()
        if (!canUseScreen()) throw unavailable()
        try {
            throughScreen(ScreenCall.OPEN_CAPTURE, ScreenRequest.Empty)
        } catch (failure: CommandFailure) {
            BrokerLog.recordFailure("Screen could not open camera")
            throw unavailable()
        }
    }

    fun unavailable() = Reasons.fail(Reason.UNAVAILABLE, "Open Receptor and try again.")
}
