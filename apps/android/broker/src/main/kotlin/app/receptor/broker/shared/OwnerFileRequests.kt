package app.receptor.broker.shared

import app.receptor.broker.BrokerApp
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.notify.BrokerNotifications
import app.receptor.broker.notify.showFileRequest
import receptor.core.cli.Call
import receptor.core.cli.CommandFailure
import receptor.core.shared.FileRequest
import receptor.core.shared.FileRequestDecision
import receptor.core.shared.FileRequests

internal class OwnerFileRequests(private val app: BrokerApp, private val store: SharedFilesStore) : FileRequests {
    override val ownerName: String get() = app.prefs.ownerName

    override fun findAbilityRefusal(call: Call): CommandFailure? = Abilities.check(app, call)

    override fun decide(request: FileRequest): FileRequestDecision {
        val now = app.clock.now()
        var decision: FileRequestDecision = FileRequestDecision.Busy
        store.change({ shared ->
            decision = shared.decideRequest(request.words, request.connectionId, now)
            if (decision == FileRequestDecision.Ask) shared.withRequest(request, now) else shared
        }) {}
        return decision
    }

    override fun showToOwner(request: FileRequest, agentName: String) {
        app.camera.end()
        BrokerNotifications.showFileRequest(app, request, agentName)
        app.changed()
    }
}
