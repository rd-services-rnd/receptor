package app.receptor.broker

import android.Manifest
import android.app.Instrumentation
import android.app.NotificationManager
import android.content.Intent
import android.graphics.Rect
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedDispatcher
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.gallery.GalleryActivity
import app.receptor.broker.gallery.GallerySeed
import app.receptor.broker.notify.BrokerNotifications
import app.receptor.broker.notify.getDestination
import app.receptor.broker.problems.ProblemWords
import app.receptor.broker.ui.getCountedString
import app.receptor.broker.ui.getStringWithArgs
import app.receptor.broker.ui.screens.settings.toText
import app.receptor.uikit.check.DeviceCheckRun
import app.receptor.uikit.check.PictureLook
import receptor.core.abilities.AbilityId
import receptor.core.problems.ProblemConcern

class MainNavigationInstrumentation : Instrumentation() {
    private val run = DeviceCheckRun(this)
    private val home by lazy { targetContext.getString(R.string.common_home) }
    private val abilities by lazy { targetContext.getString(R.string.common_abilities) }
    private val activityTab by lazy { targetContext.getString(R.string.home_activity) }
    private val installPageLink by lazy { targetContext.getString((targetContext.applicationContext as BrokerApp).installSource.toText().openPage) }
    private val moreCards by lazy {
        (1..MOST_HOME_CARDS).map { targetContext.resources.getCountedString(R.string.home_more_cards_one, R.string.home_more_cards_other, it, it) }
    }

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        start()
    }

    override fun onStart() {
        waitForIdleSync()
        GallerySeed.save(targetContext.applicationContext as BrokerApp)
        run.check("back returns from a tab to Home") {
            withPage("screen-home") {
                tap(activityTab)
                tap(abilities)
                back { finish() }
                waitForSelected(home)
            }
        }
        run.check("a cancelled back gesture stays on the tab") {
            withPage("screen-abilities") {
                waitForSelected(abilities)
                back { cancel() }
                waitForSelected(abilities)
                tap(activityTab)
            }
        }
        run.check("a cancelled back gesture stays on a page above the tabs") {
            withPage("screen-settings") {
                back { cancel() }
                waitForNoTabs()
                back { finish() }
                waitForSelected(home)
            }
        }
        run.check("the tab stays when the window becomes wide and narrow again") {
            try {
                PictureLook.prepareScreen(uiAutomation)
                PictureLook.LIGHT.apply(uiAutomation, targetContext)
                withActivity(Intent(targetContext, MainActivity::class.java)) {
                    tap(activityTab)
                    PictureLook.WIDE.apply(uiAutomation, targetContext)
                    waitForSelected(activityTab)
                    PictureLook.LIGHT.apply(uiAutomation, targetContext)
                    waitForSelected(activityTab)
                }
            } finally {
                PictureLook.restoreScreen(uiAutomation)
            }
        }
        run.check("a problem notification leaves the page the owner was last on") {
            uiAutomation.grantRuntimePermission(targetContext.packageName, Manifest.permission.POST_NOTIFICATIONS)
            ProblemConcern.entries.forEach { concern ->
                withVersionPage {
                    targetContext.startActivity(Intent(targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    waitForIdleSync()
                    waitForVersionPage()
                    openNotification(concern, ProblemWords(concern.name, text = null))
                    waitUntil("the ${concern.name} notification stayed on the version page") { findRoot() != null && !isShown(installPageLink) }
                    if (concern.getDestination() == MainActivity.OPEN_HOME) waitForSelected(home)
                }
            }
        }
        run.check("the Android access notification opens Home at the card that allows it") {
            val app = targetContext.applicationContext as BrokerApp
            app.prefs.setAbility(AbilityId.LOCATION, true)
            app.changed()
            val location = Abilities.listNeedingAccess(app).single { it.id == AbilityId.LOCATION }.name
            val words = ProblemWords.buildNeedsAccess(listOf(location), app::getStringWithArgs)
            withVersionPage {
                openNotification(ProblemConcern.ANDROID_ACCESS_OFF, words)
                waitForSelected(home)
                showEveryHomeCard()
                swipeUpTo(words.title)
            }
        }
        run.check("a tab scrolls to its last rows") {
            withPage("screen-abilities") { swipeUpTo(targetContext.getString(R.string.abilities_people)) }
        }
        run.check("a page scrolls to its last rows in a short window") {
            try {
                PictureLook.prepareScreen(uiAutomation)
                PictureLook.SHORT.apply(uiAutomation, targetContext)
                withPage("screen-settings") { swipeUpTo(targetContext.getString(R.string.settings_about)) }
            } finally {
                PictureLook.restoreScreen(uiAutomation)
            }
        }
        run.finish()
    }

    private fun withVersionPage(check: ComponentActivity.() -> Unit) =
        withActivity(Intent(targetContext, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN, MainActivity.OPEN_UPDATES)) {
            waitForVersionPage()
            check()
        }

    private fun waitForVersionPage() = waitUntil("the version page is not shown") { isShown(installPageLink) && listTabs().isEmpty() }

    private fun openNotification(concern: ProblemConcern, words: ProblemWords) {
        val notifications = targetContext.getSystemService(NotificationManager::class.java)
        BrokerNotifications.showProblem(targetContext, concern, words)
        waitUntil("no ${concern.name} notification was posted") { notifications.activeNotifications.any { it.id == concern.notificationId } }
        notifications.activeNotifications.single { it.id == concern.notificationId }.notification.contentIntent.send()
        BrokerNotifications.clearProblem(targetContext, concern)
    }

    private fun showEveryHomeCard() = waitUntil("the other Home cards are not shown") {
        findRoot()?.let(::listNodes).orEmpty().firstOrNull { row -> row.isClickable && listNodes(row).any { it.text?.toString() in moreCards } }
            ?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
    }

    private fun isShown(text: String): Boolean =
        findRoot()?.let(::listNodes).orEmpty().any { it.text?.toString() == text && it.isVisibleToUser }

    private fun swipeUpTo(text: String) = waitUntil("no swipe reached $text") {
        val page = Rect().also { findRoot()?.getBoundsInScreen(it) }
        val isReached = isShown(text)
        if (!isReached && !page.isEmpty) swipeUp(page)
        isReached
    }

    private fun swipeUp(page: Rect) {
        val from = page.top + page.height() * 7 / 10
        val to = page.top + page.height() * 4 / 10
        val output = uiAutomation.executeShellCommand("input swipe ${page.centerX()} $from ${page.centerX()} $to $SWIPE_MS")
        ParcelFileDescriptor.AutoCloseInputStream(output).use { it.readBytes() }
    }

    private fun withPage(name: String, check: ComponentActivity.() -> Unit) =
        withActivity(Intent(targetContext, GalleryActivity::class.java).putExtra(GalleryActivity.EXTRA_PAGE, name), check)

    private fun withActivity(intent: Intent, check: ComponentActivity.() -> Unit) {
        val activity = startActivitySync(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as ComponentActivity
        try {
            waitForIdleSync()
            activity.check()
        } finally {
            runOnMainSync(activity::finish)
        }
    }

    private fun ComponentActivity.back(end: BackGesture.() -> Unit) {
        val gesture = BackGesture(this)
        gesture.swipe()
        gesture.end()
    }

    private inner class BackGesture(private val activity: ComponentActivity) {
        fun swipe() {
            send { dispatchOnBackStarted(eventAt(0f)) }
            listOf(0.2f, 0.5f, 0.8f).forEach { progress -> send { dispatchOnBackProgressed(eventAt(progress)) } }
        }

        fun cancel() = send { dispatchOnBackCancelled() }

        fun finish() = send { onBackPressed() }

        private fun eventAt(progress: Float) = BackEventCompat(progress * 300, 500f, progress, BackEventCompat.EDGE_LEFT)

        private fun send(event: OnBackPressedDispatcher.() -> Unit) {
            runOnMainSync { activity.onBackPressedDispatcher.event() }
            SystemClock.sleep(FRAME_MS)
        }
    }

    private fun tap(tab: String) {
        waitUntil("no tab called $tab") { listTabs().firstOrNull { it.name == tab }?.node?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true }
        waitForSelected(tab)
    }

    private fun waitForSelected(tab: String) =
        waitUntil("$tab is not the one selected tab") { listTabs().filter { it.node.isSelected }.map { it.name } == listOf(tab) }

    private fun waitForNoTabs() = waitUntil("the tabs are still shown") { listTabs().isEmpty() }

    private fun waitUntil(problem: String, isTrue: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + TIMEOUT_MS
        while (!isTrue()) {
            check(SystemClock.uptimeMillis() < deadline) { "$problem: ${listTabs().map { "${it.name} selected=${it.node.isSelected}" }}" }
            SystemClock.sleep(POLL_MS)
        }
    }

    private fun listTabs(): List<Tab> {
        val root = findRoot() ?: return emptyList()
        val names = setOf(home, abilities, activityTab)
        return listNodes(root).filter { it.isClickable || it.isSelected }.mapNotNull { node ->
            val name = listNodes(node).firstNotNullOfOrNull { it.text?.toString() }
            if (name in names) Tab(name.orEmpty(), node) else null
        }
    }

    private fun findRoot(): AccessibilityNodeInfo? {
        uiAutomation.clearCache()
        return uiAutomation.rootInActiveWindow?.takeIf { it.packageName == targetContext.packageName }
    }

    private fun listNodes(node: AccessibilityNodeInfo): List<AccessibilityNodeInfo> =
        listOf(node) + (0 until node.childCount).mapNotNull(node::getChild).flatMap(::listNodes)

    private class Tab(val name: String, val node: AccessibilityNodeInfo)

    private companion object {
        const val TIMEOUT_MS = 10_000L
        const val POLL_MS = 100L
        const val FRAME_MS = 50L
        const val SWIPE_MS = 300
        const val MOST_HOME_CARDS = 20
    }
}
