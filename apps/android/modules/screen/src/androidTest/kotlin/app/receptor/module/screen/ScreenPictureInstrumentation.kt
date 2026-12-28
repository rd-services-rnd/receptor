package app.receptor.module.screen

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.viewinterop.AndroidView
import app.receptor.module.screen.avoid.AvoidChoice
import app.receptor.module.screen.avoid.AvoidListActions
import app.receptor.module.screen.avoid.AvoidListPage
import app.receptor.module.screen.avoid.AvoidListView
import app.receptor.module.screen.avoid.AvoidableApps
import app.receptor.module.screen.avoid.LeaveDialog
import app.receptor.module.screen.avoid.PauseNoticesPage
import app.receptor.module.screen.avoid.SavedAvoidList
import app.receptor.uikit.apps.AppChoice
import app.receptor.uikit.check.DeviceCheckRun
import app.receptor.uikit.check.PictureComparison
import app.receptor.uikit.check.PicturePage
import app.receptor.uikit.theme.ReceptorTheme
import app.receptor.uikit.touch.CoveredTouches

class ScreenPictureInstrumentation : Instrumentation() {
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

    private val pages = listOf(
        PicturePage("avoid-first") { draw { DrawList(SavedAvoidList.None(isUnreadable = false), emptySet()) } },
        PicturePage("avoid-saved") { draw { DrawList(savedList, savedList.packages, arePauseNoticesOff = true) } },
        PicturePage("avoid-not-saved") { draw { DrawList(savedList, savedList.packages + CLOCK, hasFailed = true) } },
        PicturePage("avoid-leave") {
            draw {
                DrawList(SavedAvoidList.None(isUnreadable = true), setOf(CLOCK))
                LeaveDialog(isFirst = true, {}, {})
            }
        },
        PicturePage("pause-notices") { draw { PauseNoticesPage(CoveredTouches(), {}, {}) } },
        PicturePage("acting-pill") { draw { DrawPills() } },
    )

    @Composable
    private fun DrawList(saved: SavedAvoidList, chosen: Set<String>, hasFailed: Boolean = false, arePauseNoticesOff: Boolean = false) =
        AvoidListPage(
            AvoidListView(AvoidableApps(installed, saved), AvoidChoice(saved, chosen), isBusy = false, hasFailed, arePauseNoticesOff),
            CoveredTouches(),
            AvoidListActions({}, {}, {}, {}),
        )

    @Composable
    private fun DrawPills() = Column(Modifier.fillMaxSize().safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        listOf(Color.White, Color.Black).forEach { app ->
            listOf("Claude", "Research assistant on the laptop", null).forEach { DrawPill(app, it) }
        }
    }

    @Composable
    private fun DrawPill(app: Color, agentName: String?) = Box(Modifier.fillMaxWidth().background(app), Alignment.Center) {
        val windowWidth = LocalWindowInfo.current.containerSize.width
        AndroidView({ context -> buildActingPill(context, agentName, windowWidth) {} })
    }

    private fun draw(page: @Composable () -> Unit): Activity {
        val intent = Intent(targetContext, ScreenSettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val activity = startActivitySync(intent) as ScreenSettingsActivity
        waitForIdleSync()
        runOnMainSync { activity.setContent { ReceptorTheme(ScreenLog::recordFailure, content = page) } }
        waitForIdleSync()
        return activity
    }

    private companion object {
        const val CLOCK = "com.android.deskclock"
        val installed = listOf(
            AppChoice("com.android.calendar", "Calendar"),
            AppChoice("com.android.camera2", "Camera"),
            AppChoice(CLOCK, "Clock"),
            AppChoice("com.example.work.clock", "Clock"),
            AppChoice("com.android.contacts", "Contacts"),
        )
        val savedList = SavedAvoidList.Saved(setOf("com.android.contacts", "com.example.removed"))
    }
}
