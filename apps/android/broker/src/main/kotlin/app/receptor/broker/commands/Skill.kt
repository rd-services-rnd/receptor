package app.receptor.broker.commands

import app.receptor.broker.abilities.Abilities
import app.receptor.broker.BrokerApp
import app.receptor.broker.agents.OwnerPermissions
import app.receptor.broker.modules.GuideAccess
import receptor.core.Exit
import receptor.core.cli.ArgumentParser
import receptor.core.cli.Call
import receptor.core.cli.Caller
import receptor.core.cli.Command
import receptor.core.cli.Tier
import receptor.core.cli.UsageException
import receptor.core.skills.Guide
import receptor.core.wire.ExecMode

internal class Skill(private val current: (Caller) -> PhoneGuide) : Command() {
    constructor(app: BrokerApp) : this({ PhoneGuide.current(app, it.connectionId) })

    override val name = "skill"
    override val usage = "[topic]"
    override val summary = "Print a short guide to using this phone"
    override val tier = Tier.METADATA
    override val arguments = ArgumentParser { args, _ -> args.positionals }

    override suspend fun run(call: Call): Int {
        val words = call.arguments(arguments)
        val guide = current(call.caller)
        val text = if (words.isEmpty()) guide.overview() else {
            guide.files.singleOrNull { it.topic == words.singleOrNull() }?.text
                ?: throw UsageException("Run receptor skill to see available topics.")
        }
        call.io.out(text)
        return Exit.OK
    }
}

internal class PhoneGuide(val files: List<Guide>, private val mode: ExecMode, private val abilities: String) {
    fun overview() = buildString {
        appendLine(when (mode) {
            ExecMode.SHELL -> "Android. Each call starts a fresh shell."
            ExecMode.RECEPTOR -> "Android. Run one Receptor command per call."
        })
        appendLine("Run receptor help for commands.")
        appendLine("Use receptor skill <topic> for a guide.")
        for (file in files) appendLine("  ${file.topic}  ${file.description}")
        appendLine(abilities)
    }

    companion object {
        fun current(app: BrokerApp, connectionId: String): PhoneGuide {
            val files = Guide.general.map { topic ->
                Guide.parse(topic, app.assets.open(Guide.asset(topic)).use { it.readNBytes(Guide.MAX_BYTES + 1) })
            }
            return PhoneGuide(files + GuideAccess.listFiles(app, connectionId), OwnerPermissions.getExecMode(app, connectionId), Abilities.toUsableLine(app, connectionId))
        }
    }
}
