package app.receptor.broker

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import app.receptor.broker.gallery.ApprovalPage
import app.receptor.broker.gallery.ApprovalPages
import app.receptor.broker.gallery.GalleryActivity
import app.receptor.broker.gallery.GalleryPage
import app.receptor.broker.gallery.GalleryPages
import app.receptor.broker.gallery.GallerySeed
import app.receptor.broker.ui.BrokerTheme
import app.receptor.uikit.check.DeviceCheckRun
import app.receptor.uikit.check.PictureComparison
import app.receptor.uikit.check.PictureLook
import app.receptor.uikit.check.PicturePage

class PictureInstrumentation : Instrumentation() {
    private val run = DeviceCheckRun(this)

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        start()
    }

    override fun onStart() {
        waitForIdleSync()
        GallerySeed.save(targetContext.applicationContext as BrokerApp)
        PictureComparison(this, run).comparePages(::listPages)
        run.finish()
    }

    private fun listPages(look: PictureLook): List<PicturePage> {
        if (look.drawsOnlyScreens) return GalleryPages.screens.map(::toPicturePage)
        return GalleryPages.all.map(::toPicturePage) + ApprovalPages.all.map(::toPicturePage)
    }

    private fun toPicturePage(page: GalleryPage) = PicturePage(page.name) { open(page) }

    private fun toPicturePage(page: ApprovalPage) = PicturePage(page.name) { open(page) }

    private fun open(page: GalleryPage): Activity =
        startActivitySync(Intent(targetContext, GalleryActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(GalleryActivity.EXTRA_PAGE, page.name))

    private fun open(page: ApprovalPage): Activity {
        val activity = startActivitySync(Intent(targetContext, ApprovalActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as ApprovalActivity
        waitForIdleSync()
        runOnMainSync { activity.setContent { BrokerTheme { page.draw(activity) } } }
        return activity
    }
}
