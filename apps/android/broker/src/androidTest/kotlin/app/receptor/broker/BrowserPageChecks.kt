package app.receptor.broker

import android.content.Context
import app.receptor.broker.ui.browserIntent
import app.receptor.broker.ui.toBrowserPage
import receptor.core.connect.ConnectClient

object BrowserPageChecks {
    fun verify(context: Context) {
        val browser = browserIntent(context).resolveActivity(context.packageManager)?.packageName
        val url = checkNotNull(ConnectClient.CLAUDE.askLink).toUrl("Hello")
        val page = toBrowserPage(context, url)
        check(page.dataString == url)
        check(page.resolveActivity(context.packageManager)?.packageName == browser) { "The page opens outside the browser" }
    }
}
