package app.receptor.broker.approval

import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import app.receptor.broker.NotifListener
import app.receptor.broker.risk.Risks
import app.receptor.broker.phone.visibleNotifications
import app.receptor.broker.risk.requirePermission
import receptor.core.apps.AppLabels.Fallback
import receptor.core.audit.AuditAction
import receptor.core.features.Feature
import receptor.core.cli.Reason
import receptor.core.prefs.StoredKey.Fixed
import receptor.core.prefs.StoredPeople
import receptor.core.prefs.StoredPerson
import android.Manifest
import android.app.RemoteInput
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.telecom.TelecomManager
import android.telephony.PhoneNumberUtils
import android.telephony.TelephonyManager
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.android.CallStateInput
import receptor.core.Exit
import receptor.core.cli.ArgumentParser
import receptor.core.cli.OutboundInput
import receptor.core.cli.Call
import receptor.core.cli.Command
import receptor.core.cli.CommandFailure
import receptor.core.cli.Tier
import java.util.Locale

class AllowList(private val app: BrokerApp) {
    fun all(): List<StoredPerson> = StoredPeople.parse(app.db.find(Fixed.ALLOW_LIST)) { BrokerLog.recordFailure(it) }

    fun add(name: String, number: String) {
        val e164 = normalise(number) ?: throw IllegalArgumentException("not a phone number: $number")
        save(all().filter { it.number != e164 } + StoredPerson(name, e164))
    }

    fun remove(number: String) = save(all().filter { it.number != number })

    private fun save(list: List<StoredPerson>) = app.db.save(Fixed.ALLOW_LIST, StoredPeople.toStored(list))

    fun find(who: String): StoredPerson? {
        val n = normalise(who)
        return all().firstOrNull { (n != null && it.number == n) || it.name.equals(who.trim(), ignoreCase = true) }
    }

    fun normalise(number: String): String? {
        val tm = app.getSystemService(TelephonyManager::class.java)
        val iso = (tm.simCountryIso.ifEmpty { tm.networkCountryIso }.ifEmpty { "au" }).uppercase(Locale.ROOT)
        return PhoneNumberUtils.formatNumberToE164(number, iso)
    }
}

internal fun requirePerson(person: StoredPerson?, who: String, owner: () -> String): StoredPerson =
    person ?: throw receptor.core.cli.Reasons.fail(Reason.NOT_IN_PEOPLE, "'$who' isn't in People.",
        "${owner()} can add them in Receptor, under Abilities.")

private fun recipient(app: BrokerApp, who: String): StoredPerson = requirePerson(app.allowList.find(who), who) { app.prefs.ownerName }

class SmsAllowed(private val app: BrokerApp) : Command() {
    override val feature = Feature.TEXT_MESSAGES
    override val name = "sms allowed"
    override val summary = "People the agent may text or call"
    override val tier = Tier.METADATA

    override suspend fun run(call: Call): Int {
        call.emitList(app.allowList.all().map { buildJsonObject { put("name", it.name); put("number", it.number) } },
            empty = "(nobody yet; the owner adds people in Receptor, under Abilities)")
        return Exit.OK
    }
}

class CallDial(private val app: BrokerApp) : Command() {
    override val arguments = ArgumentParser(OutboundInput::parseDial)
    override val name = "call dial"
    override val usage = "<name|number>"
    override val summary = "Phone someone in People (the call uses the speaker or earpiece as normal)"
    override val tier = Tier.OUTBOUND

    override fun outbound(call: Call) = receptor.core.cli.Outbound.CALLS

    override suspend fun check(call: Call) { recipient(app, call.arguments(arguments).recipient.value.getOrThrow()) }

    override fun describe(call: Call): receptor.core.cli.Description {
        val to = app.allowList.find(call.arguments(arguments).recipient.description)
        val name = to?.name ?: call.arguments(arguments).recipient.description
        return receptor.core.cli.Description("Make a call", listOf("To" to listOfNotNull(to?.name, to?.number?.let { displayNumber(app, it) }).joinToString(" ").ifEmpty { name }), done = "Called $name")
    }

    override suspend fun run(call: Call): Int {
        requirePermission(app, Manifest.permission.CALL_PHONE, "making calls")
        val to = recipient(app, call.arguments(arguments).recipient.value.getOrThrow())
        try {
            app.getSystemService(TelecomManager::class.java).placeCall(Uri.fromParts("tel", to.number, null), Bundle())
        } catch (e: SecurityException) {
            throw CommandFailure(Exit.DENIED, e.message ?: "not allowed to call")
        }
        app.audit.record(call.caller.connectionId, AuditAction.CALL_DIAL, "${to.name} ${to.number}", "placed")
        call.out("calling ${to.name}")
        return Exit.OK
    }
}

class CallHangup(private val app: BrokerApp) : Command() {
    override val name = "call hangup"
    override val summary = "End the current call"
    override val tier = Tier.ACT

    override fun describe(call: Call) = receptor.core.cli.Description("End the call", done = "Ended a call")

    @Suppress("DEPRECATION")
    override suspend fun run(call: Call): Int {
        requirePermission(app, Manifest.permission.ANSWER_PHONE_CALLS, "ending calls")
        val ended = app.getSystemService(TelecomManager::class.java).endCall()
        if (!ended) throw CommandFailure(Exit.FAILED, "there's no call to end")
        return Exit.OK
    }
}

class CallState(private val app: BrokerApp) : Command() {
    override val name = "call state"
    override val summary = "Whether the phone is idle, ringing or in a call"
    override val tier = Tier.READ

    override suspend fun run(call: Call): Int {
        requirePermission(app, Manifest.permission.READ_PHONE_STATE, "phone state")
        @Suppress("DEPRECATION")
        val state = CallStateInput.parse(app.getSystemService(TelephonyManager::class.java).callState,
            TelephonyManager.CALL_STATE_RINGING, TelephonyManager.CALL_STATE_OFFHOOK).label
        call.emit(buildJsonObject { put("state", state) })
        return Exit.OK
    }
}

class TelStatus(private val app: BrokerApp) : Command() {
    override val name = "tel status"
    override val summary = "SIM, carrier, signal and mobile data"
    override val tier = Tier.METADATA

    override suspend fun run(call: Call): Int {
        val tm = app.getSystemService(TelephonyManager::class.java)
        call.emit(buildJsonObject {
            put("sim", when (tm.simState) {
                TelephonyManager.SIM_STATE_READY -> "ready"
                TelephonyManager.SIM_STATE_ABSENT -> "absent"
                TelephonyManager.SIM_STATE_PIN_REQUIRED -> "locked (PIN)"
                else -> "state ${tm.simState}"
            })
            put("carrier", tm.networkOperatorName ?: "")
            put("country", tm.networkCountryIso ?: "")
            tm.signalStrength?.let { put("signal_level", "${it.level}/4") }
            put("roaming", tm.isNetworkRoaming)
            put("mobile_data", BrokerLog.catchAndRecordFailure("Mobile data state lookup failed") { tm.isDataEnabled }.getOrNull()?.toString() ?: "unknown")
        })
        return Exit.OK
    }
}

internal fun findCodeRefusal(kind: String, allowed: Boolean): CommandFailure? =
    if (!allowed) CommandFailure(Exit.DENIED, "that $kind contains a recent one-time code; relaying codes is never allowed") else null

class NotifReply(private val app: BrokerApp) : Command() {
    private fun findReplyRefusal() = findCodeRefusal("reply", Risks.isOnForCallingAgent(Risks.Switch.PASS_CODES))

    override val arguments = ArgumentParser(OutboundInput::parseReply)
    override val name = "notif reply"
    override val usage = "<id> <text>"
    override val summary = "Reply through a notification's reply box (e.g. a chat message)"
    override val tier = Tier.OUTBOUND

    override fun outbound(call: Call) = receptor.core.cli.Outbound.ANSWERS

    override fun findRefusalBeforeAsking(call: Call): CommandFailure? {
        val text = call.arguments(arguments).message.value.getOrNull() ?: return null
        return if (app.recentCodes.leaks(text)) findReplyRefusal() else null
    }

    override fun describe(call: Call): receptor.core.cli.Description {
        val id = call.arguments(arguments).recipient.description
        val sbn = runCatching { visibleNotifications(app).firstOrNull { NotifListener.idOf(it) == id } }
            .onFailure { BrokerLog.recordFailure("Could not read reply description") }.getOrNull()
        val appName = sbn?.let { app.labels.readOrUsePackageName(it.packageName, Fallback.MISSING_PACKAGE) }
        val to = sbn?.notification?.extras?.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString()
        val text = call.arguments(arguments).message.description
        return receptor.core.cli.Description("Answer a notification",
            listOfNotNull(appName?.let { "In" to it }, to?.let { "To" to it }, "Message" to text),
            done = "Answered ${to ?: "a notification"}" + (appName?.let { " in $it" } ?: ""), app = appName)
    }

    override suspend fun run(call: Call): Int {
        val id = call.arguments(arguments).recipient.value.getOrThrow()
        val text = call.arguments(arguments).message.value.getOrThrow()
        if (app.recentCodes.leaks(text)) {
            findReplyRefusal()?.let { throw it }
            Risks.recordUse(app, call.caller.connectionId, Risks.Switch.PASS_CODES, "reply to notification $id")
        }
        val sbn = visibleNotifications(app).firstOrNull { NotifListener.idOf(it) == id }
            ?: throw CommandFailure(Exit.FAILED, "no notification $id showing now")
        val action = sbn.notification.actions?.firstOrNull { it.remoteInputs?.isNotEmpty() == true }
            ?: throw CommandFailure(Exit.FAILED, "that notification has no reply box")
        val intent = Intent()
        val results = Bundle().apply { action.remoteInputs.forEach { putCharSequence(it.resultKey, text) } }
        RemoteInput.addResultsToIntent(action.remoteInputs, intent, results)
        action.actionIntent.send(app, 0, intent)
        app.audit.record(call.caller.connectionId, AuditAction.NOTIF_REPLY, "${sbn.packageName}: ${text.take(300)}", "sent")
        call.out("replied")
        return Exit.OK
    }
}

fun displayNumber(app: BrokerApp, number: String): String {
    val tm = app.getSystemService(TelephonyManager::class.java)
    val iso = (tm.simCountryIso.ifEmpty { tm.networkCountryIso }.ifEmpty { "au" }).uppercase(Locale.ROOT)
    return PhoneNumberUtils.formatNumber(number, iso) ?: number
}
