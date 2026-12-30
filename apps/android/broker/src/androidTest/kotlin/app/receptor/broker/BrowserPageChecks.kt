package app.receptor.broker

import android.content.Context
import app.receptor.broker.ui.browserIntent
import app.receptor.broker.ui.toBrowserPage
import receptor.core.connect.ConnectClient

object BrowserPageChecks {
    fun verify(context: Context) {
        val browser = checkNotNull(browserIntent().resolveActivity(context.packageManager)) { "No browser" }
        val url = checkNotNull(ConnectClient.CLAUDE.askLink).toUrl("Hello")
        val page = toBrowserPage(url)
        check(page.dataString == url)
        check(page.resolveActivity(context.packageManager) == browser) { "The page opens outside the browser" }
    }
}
