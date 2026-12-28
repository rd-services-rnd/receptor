package app.receptor.module.sms

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import app.receptor.module.sms.access.TextsActions
import app.receptor.module.sms.access.TextsPage
import app.receptor.module.sms.access.TextsPermissions
import app.receptor.uikit.check.DeviceCheckRun
import app.receptor.uikit.check.PictureComparison
import app.receptor.uikit.check.PicturePage
import app.receptor.uikit.theme.ReceptorTheme

class TextsPictureInstrumentation : Instrumentation() {
    private val run = DeviceCheckRun(this)

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        start()
    }

    override fun onStart() {
        waitForIdleSync()
        PictureComparison(this, run).comparePages { pages }
        run.finish()
    }

    private val none = TextsPermissions(canRead = false, canReceive = false, canSend = false, hasDefaultSim = true)
    private val all = TextsPermissions(canRead = true, canReceive = true, canSend = true, hasDefaultSim = true)

    private val pages = listOf(
        PicturePage("texts-not-allowed") { draw(none) },
        PicturePage("texts-refused") { draw(none, isRefused = true) },
        PicturePage("texts-no-sim") { draw(all.copy(hasDefaultSim = false)) },
        PicturePage("texts-ready") { draw(all) },
    )

    private fun draw(permissions: TextsPermissions, isRefused: Boolean = false): Activity {
        val intent = Intent(targetContext, TextsSettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val activity = startActivitySync(intent) as TextsSettingsActivity
        waitForIdleSync()
        runOnMainSync {
            activity.setContent {
                ReceptorTheme(TextsLog::recordFailure) { TextsPage(permissions, isRefused, TextsActions({}, {}, {}, {})) }
            }
        }
        waitForIdleSync()
        return activity
    }
}
