package receptor.core.abilities

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import receptor.core.Exit
import receptor.core.approval.OwnerRequestRefusals
import receptor.core.audit.AuditAction
import receptor.core.audit.AuditLog
import receptor.core.cli.Args
import receptor.core.cli.ArgumentParser
import receptor.core.cli.Call
import receptor.core.cli.Command
import receptor.core.cli.Description
import receptor.core.cli.Opt
import receptor.core.cli.Tier
import receptor.core.cli.parseArgument
import receptor.core.items.buildItem
import receptor.core.shared.RequestWords

interface PermissionRequests {
    val ownerName: String
    fun isOnThisPhone(ability: AbilityId): Boolean
    fun canUse(connectionId: String, ability: AbilityId): Boolean
    fun decide(wanted: PermissionRequest): PermissionRequestDecision
    fun showToOwner(request: PermissionRequest, agentName: String)
}

class PermsRequestInput(val abilities: Set<AbilityId>, val words: RequestWords) {
    companion object {
        fun parse(args: Args): PermsRequestInput {
            val abilities = args.positionals.map { AbilityId.find(it) ?: throw PermissionRequestText.buildUnknown(it) }.toSet()
            if (abilities.isEmpty()) throw PermissionRequestText.buildNoneNamed()
            if (abilities.size > PermissionRequest.MAX_ABILITIES) throw PermissionRequestText.buildTooMany()
            return PermsRequestInput(abilities, RequestWords.parse(args.opt("why").orEmpty(), PermissionRequestText.MISSING_WHY))
        }
    }
}

class PermsRequest(
    private val requests: PermissionRequests,
    private val createId: () -> String,
    private val audit: () -> AuditLog,
) : Command() {
    override val name = "perms request"
    override val usage = "<ability>..."
    override val summary = "Ask the owner to turn on up to ${PermissionRequest.MAX_ABILITIES} abilities for you"
    override val tier = Tier.METADATA
    override val options = listOf(Opt("why", "TEXT", "what you need it for, shown to the owner as your words"))
    override val arguments = ArgumentParser { args, record -> parseArgument(record) { PermsRequestInput.parse(args) } }
    override val details = "Answers at once. The owner decides on the phone. Run it again to see whether it's on."

    override fun describe(call: Call) = Description("Ask to use an ability", done = "Asked to use an ability")

    override suspend fun run(call: Call): Int {
        val input = call.arguments(arguments).getOrThrow()
        input.abilities.firstOrNull { !requests.isOnThisPhone(it) }?.let { throw PermissionRequestText.buildNotOnThisPhone(it) }
        val connectionId = call.caller.connectionId
        val needed = input.abilities.filterNot { requests.canUse(connectionId, it) }.toSet()
        val open = if (needed.isEmpty()) null else ask(call, PermissionRequest.build(createId(), connectionId, needed, input.words, call.io.clock.now()))
        call.emitList(input.abilities.map { toRow(it, isNeeded = it in needed, open) })
        return Exit.OK
    }

    private fun ask(call: Call, wanted: PermissionRequest): PermissionRequest = when (val decision = requests.decide(wanted)) {
        is PermissionRequestDecision.Ask -> decision.request.also {
            audit().record(it.connectionId, AuditAction.PERMS_REQUEST, "${it.abilities.joinToString(", ") { ability -> ability.key }}: ${it.words.text}")
            requests.showToOwner(it, call.caller.clientName)
        }
        is PermissionRequestDecision.Waiting -> decision.request
        is PermissionRequestDecision.Declined -> throw PermissionRequestText.buildDeclined(requests.ownerName, decision.notAsked)
        PermissionRequestDecision.Busy -> throw OwnerRequestRefusals.buildBusy()
    }

    private fun toRow(ability: AbilityId, isNeeded: Boolean, open: PermissionRequest?): JsonObject = buildItem(
        "ability" to JsonPrimitive(ability.key),
        "state" to JsonPrimitive(
            when {
                !isNeeded -> "on"
                open != null && ability in open.abilities -> "waiting"
                else -> "declined"
            },
        ),
        "expires" to open?.expiresText?.takeIf { isNeeded && ability in open.abilities }?.let(::JsonPrimitive),
    )
}
