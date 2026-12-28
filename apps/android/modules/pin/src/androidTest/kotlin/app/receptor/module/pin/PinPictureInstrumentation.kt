package app.receptor.module.pin

import android.app.Activity
import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import android.widget.EditText
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import app.receptor.uikit.check.DeviceCheckRun
import app.receptor.uikit.check.PictureComparison
import app.receptor.uikit.check.PictureLook
import app.receptor.uikit.check.PicturePage
import app.receptor.uikit.fingerprint.rememberFingerprint
import app.receptor.uikit.theme.ReceptorTheme
import app.receptor.uikit.touch.CoveredTouches
import receptor.core.modules.pin.PinEntryPage
import receptor.core.modules.pin.PinTarget

class PinPictureInstrumentation : Instrumentation() {
    private val run = DeviceCheckRun(this)
    private val lockScreen = PinRoute.SetPin(PinTarget.LOCK_SCREEN, "Lock screen")
    private val savedApp = PinRoute.SetPin(PinSeed.INSTALLED_APP, "Clock")

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        start()
    }

    override fun onStart() {
        waitForIdleSync()
        PictureComparison(this, run).comparePages { pages }
        checkOpeningFromReceptor()
        PinSeed.clear(targetContext)
        run.finish()
    }

    private val pages = listOf(
        PicturePage("pins-none") { open(PinSeed::clear) },
        PicturePage("pins-saved") { open(PinSeed::save) },
        PicturePage("pins-full") { draw(PinSeed::clear) { PinListPage(PinSeed.fullList, PinChange.SAVED, CoveredTouches(), onUp = {}) {} } },
        PicturePage("choose-app") { draw(PinSeed::clear) { ChooseAppPage(PinSeed.apps, CoveredTouches(), {}) {} } },
        PicturePage("lock-screen-pin-new") { draw(PinSeed::clear) { DrawSetPin(lockScreen) }.also { settlePinFields() } },
        PicturePage("app-pin-saved") { draw(PinSeed::save) { DrawSetPin(savedApp) }.also { settlePinFields() } },
        PicturePage("app-pin-unreadable") { draw(PinSeed::saveUnreadable) { DrawSetPin(savedApp) }.also { settlePinFields() } },
        PicturePage("pin-too-short") { draw(PinSeed::clear) { DrawSetPin(lockScreen) }.also { type("50", "") } },
        PicturePage("pins-differ") { draw(PinSeed::clear) { DrawSetPin(lockScreen) }.also { type("5001", "5002") } },
        PicturePage("forget-app-pin") {
            draw(PinSeed::save) {
                DrawSetPin(savedApp)
                ForgetPinSheet(PinStore(targetContext), savedApp, rememberFingerprint(PinLog::recordFailure) {}, {}, {})
            }.also { settlePinFields() }
        },
    )

    private fun checkOpeningFromReceptor() {
        run.check("Receptor opens the lock-screen PIN page") {
            openPage(RECEPTOR_ALIAS, PinEntryPage.LOCK_SCREEN).also { settlePinFields() }.finishAndWait()
        }
        run.check("another page name from Receptor opens the list") { checkOpensList(RECEPTOR_ALIAS, PinSeed.INSTALLED_APP) }
        run.check("the launcher icon ignores the page name") { checkOpensList(PinActivity::class.java.name, PinEntryPage.LOCK_SCREEN) }
    }

    private fun checkOpensList(component: String, page: String) {
        val activity = openPage(component, page)
        SystemClock.sleep(LIST_SETTLE_MS)
        val fields = listFieldsOnScreen()
        activity.finishAndWait()
        check(fields.isEmpty()) { "The page has ${fields.size} PIN fields" }
    }

    private fun openPage(component: String, page: String): Activity {
        PinSeed.clear(targetContext)
        val intent = Intent().setClassName(targetContext, component).putExtra(PinEntryPage.EXTRA, page)
        return startActivitySync(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK))
    }

    private fun Activity.finishAndWait() {
        runOnMainSync(::finish)
        val deadline = SystemClock.uptimeMillis() + FIELDS_TIMEOUT_MS
        while (!isDestroyed && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(POLL_MS)
        check(isDestroyed) { "The page did not close" }
    }

    @Composable
    private fun DrawSetPin(route: PinRoute.SetPin) = SetPinPage(PinStore(targetContext), route, CoveredTouches(), {}, {})

    private fun open(seed: (Context) -> Unit): Activity {
        seed(targetContext)
        return startActivitySync(Intent(targetContext, PinActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun draw(seed: (Context) -> Unit, page: @Composable () -> Unit): Activity {
        val activity = open(seed) as PinActivity
        waitForIdleSync()
        runOnMainSync { activity.setContent { ReceptorTheme(PinLog::recordFailure, content = page) } }
        waitForIdleSync()
        return activity
    }

    private fun type(pin: String, again: String) {
        val (first, second) = settlePinFields()
        runOnMainSync {
            first.setText(pin)
            if (again.isNotEmpty()) second.setText(again)
            second.requestFocus()
        }
        if (again.isNotEmpty()) runOnMainSync { first.requestFocus() }
        waitForIdleSync()
    }

    private fun settlePinFields(): List<EditText> {
        val deadline = SystemClock.uptimeMillis() + FIELDS_TIMEOUT_MS
        while (true) {
            val fields = listFieldsOnScreen()
            if (fields.size == 2 && fields.first().isFocused) return fields.also(::hideCursors)
            check(SystemClock.uptimeMillis() < deadline) { "The page has ${fields.size} PIN fields and the first isn't focused" }
            SystemClock.sleep(POLL_MS)
        }
    }

    private fun listFieldsOnScreen(): List<EditText> {
        var fields = emptyList<EditText>()
        runOnMainSync { fields = WindowInspector.getGlobalWindowViews().flatMap(::listPinFields) }
        return fields
    }

    private fun hideCursors(fields: List<EditText>) = runOnMainSync { fields.forEach { it.isCursorVisible = false } }

    private fun listPinFields(view: View): List<EditText> = when (view) {
        is EditText -> listOf(view)
        is ViewGroup -> (0 until view.childCount).flatMap { listPinFields(view.getChildAt(it)) }
        else -> emptyList()
    }

    private companion object {
        const val FIELDS_TIMEOUT_MS = 5_000L
        const val POLL_MS = 20L
        const val LIST_SETTLE_MS = 1_000L
        const val RECEPTOR_ALIAS = "app.receptor.module.pin.PinSettingsActivity"
    }
}
