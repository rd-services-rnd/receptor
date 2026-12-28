package app.receptor.broker.commands

import app.receptor.broker.abilities.Abilities
import app.receptor.broker.BrokerApp
import app.receptor.broker.agents.OwnerPermissions
import receptor.core.cli.Caller
import receptor.core.policy.ModeText

object Help {
    fun intro(app: BrokerApp, caller: Caller): String {
        val agent = OwnerPermissions.findAgent(app, caller.connectionId) ?: return ""
        val owner = app.prefs.ownerName
        return "You are \"${caller.clientName}\" (${ModeText.toTitle(agent.view)}). Receptor's commands that send,\n" +
            "call or share may ask $owner on the phone first; that is their setting, not yours. Use\n" +
            "those commands: pressing Send in an app is not a way round them, and $owner sees\n" +
            "everything you press and send.\n\n" + Abilities.toUsableLine(app, caller.connectionId)
    }
}
