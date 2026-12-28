package app.receptor.broker.phone

import app.receptor.broker.BrokerApp
import receptor.core.update.UpdateFeedCheck
import receptor.core.update.UpdateFeedResult

class FeedUpdates(private val app: BrokerApp) {
    fun findLastCheck(): UpdateFeedCheck? = app.prefs.findUpdateFeedCheck()

    fun handleFeed(found: UpdateFeedResult) {
        app.prefs.saveUpdateFeedCheck(UpdateFeedCheck(found, checkedAtMs = app.clock.now()))
        app.changed()
    }
}
