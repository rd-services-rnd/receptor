package app.receptor.broker.risk

import app.receptor.broker.apps.AppGate
import app.receptor.broker.BrokerApp
import app.receptor.broker.phone.HiddenNotifications
import app.receptor.broker.modules.ModuleClient
import app.receptor.broker.screen.checkScreenAllowed
import receptor.core.apps.AppLabels.Fallback
import receptor.core.Exit
import receptor.core.cli.Call
import receptor.core.cli.CommandFailure
import receptor.core.cli.Reason
import receptor.core.cli.Reasons
import receptor.core.modules.screen.Window
import receptor.core.modules.screen.ScreenCall
import receptor.core.modules.screen.ScreenRequest
import receptor.core.modules.screen.ScreenPinMask
import receptor.core.policy.RecentCodes
import receptor.core.screen.HiddenNotificationText
import receptor.core.screen.ScreenShotContent
import receptor.core.screen.ScreenWindowText

object ScreenShotGuard {
    internal suspend fun capture(client: ModuleClient, pkg: String, checkWindows: (List<Window>) -> Unit): ByteArray {
        val answer = client.call(ScreenCall.SCREENSHOT, ScreenRequest.TargetApp(pkg))
        checkWindows(answer.value.windows)
        return checkNotNull(answer.png)
    }

    fun requireNothingHiddenShown(app: BrokerApp, call: Call, windows: List<Window>) {
        val hiddenAppLabels = app.denyList.listHiddenPackages().map { app.labels.readOrUsePackageName(it, Fallback.ANY_FAILURE) }.toSet()
        requireNothingHiddenShown(
            windows, { checkScreenAllowed(app, call, it, OwnScreenGuard.Use.READ) }, app.typedPinMask,
            AppGate.findHomePackage(app), HiddenNotifications.readText(app), app.recentCodes, hiddenAppLabels,
        )
    }

    internal fun requireNothingHiddenShown(
        windows: List<Window>,
        checkPackage: (String) -> Unit,
        pinMask: ScreenPinMask,
        home: String?,
        hidden: HiddenNotificationText,
        recentCodes: RecentCodes,
        hiddenAppLabels: Set<String>,
    ) {
        if (windows.isEmpty()) throw CommandFailure(Exit.RETRY_LATER, "couldn't read the windows on screen yet")
        val texts = windows.map { window ->
            val pkg = window.packageName ?: throw CommandFailure(Exit.RETRY_LATER, "couldn't read every window on screen yet")
            checkPackage(pkg)
            ScreenWindowText(pkg, window.active, pkg == home, window.texts)
        }
        if (windows.any(pinMask::hasMaskedFields)) {
            throw Reasons.fail(Reason.HIDDEN, "A field that a saved PIN was typed into, or its app, is on screen, so Receptor won't take a screenshot.",
                "Use `receptor screen dump` instead. Screenshots stay refused while that field is on screen, until the next `screen pin` or a restart.")
        }
        windows.forEach { recentCodes.seeScreen(it.texts) }
        when (ScreenShotContent.toVerdict(texts, hidden, recentCodes, hiddenAppLabels)) {
            ScreenShotContent.Verdict.CLEAR -> Unit
            ScreenShotContent.Verdict.SHOWS_CODE -> throw Reasons.fail(Reason.HIDDEN, "A one-time code is on screen, so Receptor won't take a screenshot.",
                "Wait until it has gone. `receptor screen dump` shows the screen with codes hidden.")
            ScreenShotContent.Verdict.NOTIFICATIONS_UNREADABLE -> throw HiddenNotifications.buildUnreadableRefusal()
            ScreenShotContent.Verdict.SHOWS_HIDDEN_APP -> throw Reasons.fail(Reason.HIDDEN, "An app hidden from agents is showing in Recents or on the home screen.",
                "Go to another screen first. Don't look for another way to read it.")
            ScreenShotContent.Verdict.SHOWS_HIDDEN_NOTIFICATION -> throw Reasons.fail(Reason.HIDDEN, "A notification from Receptor or an app hidden from agents is on screen.",
                "Wait until it has gone. Don't look for another way to read it.")
        }
    }

}
