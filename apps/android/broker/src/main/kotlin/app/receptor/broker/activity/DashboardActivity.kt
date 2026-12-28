package app.receptor.broker.activity

import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import app.receptor.broker.risk.Risks
import receptor.core.audit.ActivityPage
import receptor.core.audit.ActivityPageRequest
import receptor.core.audit.SyncedAbilities

object DashboardActivity {
    fun listPage(app: BrokerApp, request: ActivityPageRequest): ActivityPage = Risks.readBetweenSwitches {
        ActivityPage.build(
            request = request,
            listNewestBefore = app.audit::listNewestBefore,
            stored = Risks.listStored(app),
            riskEntries = app.audit.listWithActions(SyncedAbilities.RISK_ACTIONS),
            isLogFromGenesis = app.audit.isFromGenesis(),
            recordInputFailure = BrokerLog::recordFailure,
        )
    }
}
