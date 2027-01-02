package app.receptor.broker.phone

import app.receptor.broker.BrokerApp
import app.receptor.broker.risk.Risks
import app.receptor.broker.approval.displayNumber
import app.receptor.broker.approval.findCodeRefusal
import app.receptor.broker.approval.requirePerson
import java.util.concurrent.atomic.AtomicBoolean
import receptor.core.Exit
import receptor.core.audit.AuditAction
import receptor.core.cli.ArgumentParser
import receptor.core.cli.Call
import receptor.core.cli.Command
import receptor.core.cli.CommandFailure
import receptor.core.cli.Description
import receptor.core.cli.Outbound
import receptor.core.cli.OutboundInput
import receptor.core.cli.Tier
import receptor.core.features.Feature
import receptor.core.modules.texts.TextsCall
import receptor.core.modules.texts.TextsRefusal
import receptor.core.modules.texts.TextsRequest
import receptor.core.prefs.StoredPerson

class SmsSend internal constructor(
    private val findPerson: (String) -> StoredPerson?,
    private val owner: () -> String,
    private val showNumber: (String) -> String,
    private val leaksCode: (String) -> Boolean,
    private val canPassCodes: () -> Boolean,
    private val recordCodeUse: (String, String) -> Unit,
    private val recordAudit: (String, AuditAction, String, String) -> Unit,
    private val requireSendAccess: () -> Unit,
    private val submit: suspend (TextsRequest.Send, onDispatch: () -> Unit) -> Unit,
) : Command() {
    constructor(app: BrokerApp) : this(
        { app.allowList.find(it) }, { app.prefs.ownerName }, { displayNumber(app, it) },
        app.recentCodes::leaks, { Risks.isOnForCallingAgent(Risks.Switch.PASS_CODES) },
        { actor, detail -> Risks.recordUse(app, actor, Risks.Switch.PASS_CODES, detail) },
        { actor, action, detail, outcome -> app.audit.record(actor, action, detail, outcome) },
        { app.texts.requireSendAccess(app.prefs.ownerName) },
        { request, onDispatch -> app.moduleClient.call(TextsCall.SEND, request, onDispatch) },
    )

    override val feature = Feature.TEXT_MESSAGES
    override val arguments = ArgumentParser(OutboundInput::parseSms)
    override val name = "sms send"
    override val usage = "<name|number> <text>"
    override val summary = "Send a text to someone in People"
    override val tier = Tier.OUTBOUND
    override val details = "The owner may be asked first and sees the exact text (their setting). Messages containing a recent one-time code are refused."

    override fun outbound(call: Call) = Outbound.TEXTS

    override suspend fun check(call: Call) {
        val to = findRecipient(call)
        val text = call.arguments(arguments).message.requireForCheck()
        buildRequest(call, to.number, text)
        call.extra[RECIPIENT_NUMBER] = to.number
    }

    override fun findRefusalBeforeAsking(call: Call): CommandFailure? {
        try {
            requireSendAccess()
        } catch (failure: CommandFailure) {
            return failure
        }
        val text = call.arguments(arguments).message.value.getOrNull() ?: return null
        return if (leaksCode(text)) findCodeRefusal("message", canPassCodes()) else null
    }

    override fun recordRefusal(call: Call, failure: CommandFailure) {
        val number = call.extra[RECIPIENT_NUMBER] ?: return
        if (failure.code == Exit.DENIED && failure.refusal == null && leaksCode(call.arguments(arguments).message.description)) {
            recordAudit(call.caller.connectionId, AuditAction.SMS_REFUSED, "one-time code in message to $number", "denied")
        }
    }

    override fun describe(call: Call): Description {
        val input = call.arguments(arguments)
        val to = call.extra[RECIPIENT_NUMBER]?.let(findPerson) ?: findPerson(input.recipient.description)
        val name = to?.name ?: input.recipient.description
        val display = listOfNotNull(to?.name, to?.number?.let(showNumber)).joinToString(" ").ifEmpty { name }
        return Description("Send a text", listOf("To" to display, "Message" to input.message.description), done = "Sent a text to $name")
    }

    override suspend fun run(call: Call): Int {
        requireSendAccess()
        val number = checkNotNull(call.extra[RECIPIENT_NUMBER])
        val to = requirePerson(findPerson(number)?.takeIf { it.number == number }, number, owner)
        val text = call.arguments(arguments).message.value.getOrThrow()
        val actor = call.caller.connectionId
        if (leaksCode(text)) {
            findCodeRefusal("message", canPassCodes())?.let {
                recordRefusal(call, it)
                throw it
            }
            recordCodeUse(actor, "text to ${to.number}")
        }
        val request = buildRequest(call, to.number, text)
        submitAndRecord(request, actor, "to ${to.name} ${to.number}: ${text.take(300)}")
        call.out("sent to ${to.name}")
        return Exit.OK
    }

    private suspend fun submitAndRecord(request: TextsRequest.Send, actor: String, detail: String) {
        val isDispatched = AtomicBoolean()
        var wasRefused = false
        var wasSent = false
        try {
            submit(request) { isDispatched.set(true) }
            wasSent = true
        } catch (failure: CommandFailure) {
            wasRefused = failure.code != Exit.UNAVAILABLE && failure.code != Exit.TIMEOUT
            throw if (isDispatched.get() && !wasRefused) toUnconfirmedFailure(failure) else failure
        } finally {
            val outcome = when {
                wasSent -> "sent"
                wasRefused || !isDispatched.get() -> "failed"
                else -> "no confirmation"
            }
            recordAudit(actor, AuditAction.SMS_SEND, detail, outcome)
        }
    }

    private fun toUnconfirmedFailure(failure: CommandFailure) = CommandFailure(
        failure.code, "${failure.message} The text may have been sent.", failure.refusal,
        "Check content://sms/sent before you send it again.", mayHaveHappened = true,
    )

    private fun findRecipient(call: Call): StoredPerson {
        val who = call.arguments(arguments).recipient.value.getOrThrow()
        return requirePerson(findPerson(who), who, owner)
    }

    private fun buildRequest(call: Call, number: String, text: String): TextsRequest.Send = try {
        TextsRequest.Send(number, text)
    } catch (_: IllegalArgumentException) {
        call.recordInputFailure("Invalid text submission")
        throw TextsRefusal.INVALID.toFailure()
    }

    companion object {
        private const val RECIPIENT_NUMBER = "smsRecipientNumber"
    }
}
