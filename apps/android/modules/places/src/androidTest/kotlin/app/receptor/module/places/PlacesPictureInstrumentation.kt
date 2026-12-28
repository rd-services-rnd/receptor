package app.receptor.module.places

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import app.receptor.module.places.access.LocationAccess
import app.receptor.module.places.access.PlacesActions
import app.receptor.module.places.access.PlacesPage
import app.receptor.uikit.check.DeviceCheckRun
import app.receptor.uikit.check.PictureComparison
import app.receptor.uikit.check.PicturePage
import app.receptor.uikit.theme.ReceptorTheme

class PlacesPictureInstrumentation : Instrumentation() {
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

    private val none = LocationAccess(hasAny = false, hasPrecise = false, hasAllTheTime = false, isPhoneLocationOn = true)
    private val all = LocationAccess(hasAny = true, hasPrecise = true, hasAllTheTime = true, isPhoneLocationOn = true)

    private val pages = listOf(
        PicturePage("places-not-allowed") { draw(none) },
        PicturePage("places-approximate") { draw(none.copy(hasAny = true)) },
        PicturePage("places-in-use") { draw(all.copy(hasAllTheTime = false)) },
        PicturePage("places-refused") { draw(all.copy(hasAllTheTime = false), isRefused = true) },
        PicturePage("places-phone-off") { draw(all.copy(isPhoneLocationOn = false)) },
        PicturePage("places-ready") { draw(all) },
    )

    private fun draw(access: LocationAccess, isRefused: Boolean = false): Activity {
        val intent = Intent(targetContext, PlacesSettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val activity = startActivitySync(intent) as PlacesSettingsActivity
        waitForIdleSync()
        runOnMainSync {
            activity.setContent {
                ReceptorTheme(PlacesLog::recordFailure) { PlacesPage(access, isRefused, PlacesActions({}, {}, {}, {})) }
            }
        }
        waitForIdleSync()
        return activity
    }
}
