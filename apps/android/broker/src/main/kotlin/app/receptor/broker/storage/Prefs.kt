package app.receptor.broker.storage

import android.database.sqlite.SQLiteDatabase
import app.receptor.broker.upgrade.keepsCamera
import app.receptor.broker.upgrade.withoutCameraRisk
import app.receptor.broker.BrokerLog
import app.receptor.broker.BuildConfig
import receptor.core.gateway.GatewayAccount
import receptor.core.gateway.GatewaySignIn
import receptor.core.connection.HostedKind
import receptor.core.setup.SetupPlace
import receptor.core.wire.HostedGiveUpAsk
import receptor.core.prefs.OwnerName
import receptor.core.prefs.SetupStep
import receptor.core.abilities.AbilityId
import receptor.core.wire.TrafficPath
import receptor.core.prefs.StoredKey
import receptor.core.prefs.StoredKey.Fixed
import receptor.core.prefs.StoredKey.Family
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import receptor.core.Clock
import receptor.core.ReceptorJson
import receptor.core.net.SitePattern
import receptor.core.policy.AgentRecord
import receptor.core.policy.Answer
import receptor.core.notifications.WideAccess
import receptor.core.prefs.StoredAgent
import receptor.core.prefs.StoredAppRules
import receptor.core.prefs.StoredSiteRules
import receptor.core.prefs.StoredSwitch
import receptor.core.prefs.StoredTraffic
import receptor.core.prefs.StoredWideAccess
import receptor.core.features.Features
import receptor.core.sandbox.SandboxLimit
import receptor.core.shared.PhotoIndexDeletion
import receptor.core.shared.PhotoSearchSettings
import receptor.core.shared.PhotoSearchSwitch
import receptor.core.update.UpdateFeedCheck



class Prefs(private val db: Db, private val clock: Clock, private val getFeatures: () -> Features) {

    private fun PhotoSearchSwitch.toStoredKey() = when (this) {
        PhotoSearchSwitch.SUBJECT -> Fixed.PHOTO_SEARCH_SUBJECT
        PhotoSearchSwitch.TEXT -> Fixed.PHOTO_SEARCH_TEXT
    }

    fun getPendingPhotoIndexDeletion(): PhotoIndexDeletion =
        PhotoIndexDeletion.parse(db.find(Fixed.PHOTO_SEARCH_PENDING_DELETE), BrokerLog::recordFailure)

    fun addPendingPhotoIndexDeletion(deletion: PhotoIndexDeletion) {
        db.transaction {
            val combined = getPendingPhotoIndexDeletion() + deletion
            if (combined.isPending) db.save(Fixed.PHOTO_SEARCH_PENDING_DELETE, combined.stored)
        }
    }

    fun clearPendingPhotoIndexDeletion(completed: PhotoIndexDeletion) {
        db.transaction {
            if (getPendingPhotoIndexDeletion() == completed) db.delete(Fixed.PHOTO_SEARCH_PENDING_DELETE)
        }
    }

    fun isPhotoSearchOn(switch: PhotoSearchSwitch): Boolean = StoredSwitch.parse(db.find(switch.toStoredKey())).isOn

    fun getPhotoSearchSettings() = PhotoSearchSettings(
        isSubjectOn = isPhotoSearchOn(PhotoSearchSwitch.SUBJECT),
        isTextOn = isPhotoSearchOn(PhotoSearchSwitch.TEXT),
    )

    fun setPhotoSearch(switch: PhotoSearchSwitch, on: Boolean) = db.save(switch.toStoredKey(), if (on) "1" else "0")

    var ownerName: String
        get() = OwnerName.Source.OWNER_SETTINGS.parse(db.find(Fixed.OWNER_NAME))
        set(v) = db.save(Fixed.OWNER_NAME, v.trim())

    fun findAgent(connectionId: String): AgentRecord? =
        findStoredAgent(connectionId)?.let(getFeatures()::toAllowed)

    internal fun findStoredAgent(connectionId: String): AgentRecord? =
        StoredAgent.parse(db.find(Family.AGENT.toKey(connectionId)), BrokerLog::recordFailure)

    fun saveAgent(connectionId: String, record: AgentRecord): Boolean =
        db.transaction {
            val connection = db.findConnection(connectionId) ?: return@transaction false
            if (!connection.kind.permits(record.settings)) return@transaction false
            val before = findStoredAgent(connectionId)
            db.save(Family.AGENT.toKey(connectionId), StoredAgent.toStored(record))
            if (record != before) restartWideAccess(connectionId, record)
            true
        }

    fun saveAgentIfUnchanged(connectionId: String, before: AgentRecord, after: AgentRecord): Boolean = db.transaction {
        findAgent(connectionId) == before && saveAgent(connectionId, after)
    }

    private fun restartWideAccess(connectionId: String, record: AgentRecord) {
        if (record.settings.sendsUnaskedAfterReading) saveWideAccess(connectionId, WideAccess.buildStarted(clock.now()))
        else db.delete(Family.WIDE_ACCESS.toKey(connectionId))
    }

    fun findWideAccess(connectionId: String): WideAccess? =
        StoredWideAccess.parse(db.find(Family.WIDE_ACCESS.toKey(connectionId)), BrokerLog::recordFailure)

    fun saveWideAccessIfUnchanged(connectionId: String, before: WideAccess?, after: WideAccess): Boolean =
        db.writeIfConnectionExists(connectionId) {
            val isUnchanged = findWideAccess(connectionId) == before
            if (isUnchanged) saveWideAccess(connectionId, after)
            isUnchanged
        } == true

    private fun saveWideAccess(connectionId: String, access: WideAccess) =
        db.save(Family.WIDE_ACCESS.toKey(connectionId), StoredWideAccess.toStored(access))

    fun getSandboxLimit(connectionId: String): SandboxLimit {
        val stored = db.find(Family.SANDBOX_LIMIT.toKey(connectionId)) ?: return SandboxLimit.DEFAULT
        return SandboxLimit.find(stored) ?: SandboxLimit.DEFAULT.also { BrokerLog.recordFailure("Invalid stored sandbox limit") }
    }

    fun saveSandboxLimit(connectionId: String, limit: SandboxLimit): Boolean =
        db.writeIfConnectionExists(connectionId) { db.save(Family.SANDBOX_LIMIT.toKey(connectionId), limit.key) } != null

    fun isAbilityOn(id: AbilityId): Boolean = StoredSwitch.parse(db.find(Family.ABILITY.toKey(id.key))).isOn
    fun setAbility(id: AbilityId, on: Boolean) = db.save(Family.ABILITY.toKey(id.key), if (on) "1" else "0")

    fun isAgentAbilityOn(connectionId: String, id: AbilityId): Boolean =
        when (StoredSwitch.parse(db.find(StoredKey.AgentAbility(connectionId, id)))) {
            StoredSwitch.ABSENT -> !id.needsAgentOptIn
            StoredSwitch.ON -> true
            StoredSwitch.OFF -> false
            StoredSwitch.OTHER -> {
                BrokerLog.recordFailure("Invalid stored agent ability switch")
                false
            }
        }

    fun setAgentAbility(connectionId: String, id: AbilityId, on: Boolean) =
        db.save(StoredKey.AgentAbility(connectionId, id), if (on) "1" else "0")

    fun chosen(id: AbilityId): Set<String> = db.find(Family.CHOSEN.toKey(id.key))?.split('\n')?.filter { it.isNotEmpty() }?.toSet() ?: emptySet()
    fun setChosen(id: AbilityId, values: Set<String>) = db.save(Family.CHOSEN.toKey(id.key), values.sorted().joinToString("\n"))

    @Serializable
    data class AppRule(val allowed: Boolean, val decidedAt: Long, val lastUsed: Long = 0,
        val canRead: Boolean = true,
        val canAct: Boolean = true,
        val canActWithoutAsking: Boolean = true,
    ) {
        companion object {
            fun buildAfterUse(rule: AppRule?, usedAtMs: Long): AppRule? = rule?.takeIf { it.allowed }?.copy(lastUsed = usedAtMs)

            fun buildAllowedByOwner(decidedAtMs: Long, lastUsedMs: Long): AppRule = AppRule(true, decidedAtMs, lastUsedMs)

            fun buildAfterAnswer(answer: Answer, answeredAtMs: Long): AppRule? = when (answer) {
                Answer.APPROVED -> buildAllowedByOwner(answeredAtMs, answeredAtMs)
                Answer.DECLINED -> AppRule(false, answeredAtMs)
                Answer.NO_ANSWER, Answer.PAUSED -> null
            }
        }
    }

    fun apps(): Map<String, AppRule> = StoredAppRules.parse(db.find(Fixed.APPS), AppRule.serializer()) {
        BrokerLog.recordFailure(it)
    }

    fun setApp(pkg: String, rule: AppRule?) = db.transaction {
        val m = apps().toMutableMap()
        if (rule == null) m.remove(pkg) else m[pkg] = rule
        db.save(Fixed.APPS, ReceptorJson.encodeToString(MapSerializer(String.serializer(), AppRule.serializer()), m))
    }

    fun allowedSites(): List<SitePattern> = StoredSiteRules.parse(db.find(Fixed.ALLOWED_SITES)) { BrokerLog.recordFailure(it) }

    fun saveAllowedSites(sites: List<SitePattern>) = db.save(Fixed.ALLOWED_SITES, StoredSiteRules.toStored(sites))

    fun blockedSites(): List<SitePattern> = StoredSiteRules.parse(db.find(Fixed.BLOCKED_SITES)) { BrokerLog.recordFailure(it) }

    fun saveBlockedSites(sites: List<SitePattern>) = db.save(Fixed.BLOCKED_SITES, StoredSiteRules.toStored(sites))

    val hasAcceptedTerms: Boolean
        get() = StoredSwitch.parse(db.find(Fixed.TERMS_ACCEPTED)).isOn

    fun acceptTerms() = db.save(Fixed.TERMS_ACCEPTED, "1")

    var setupDone: Boolean
        get() = StoredSwitch.parse(db.find(Fixed.SETUP_DONE)).isOn
        set(v) = db.save(Fixed.SETUP_DONE, if (v) "1" else "0")

    fun findSetupPlace(): SetupPlace = SetupPlace.parse(db.find(Fixed.SETUP_PLACE), BrokerLog::recordFailure)

    fun changeSetupPlace(change: (SetupPlace) -> SetupPlace) = db.transaction {
        val before = findSetupPlace()
        val after = change(before)
        if (after != before) db.save(Fixed.SETUP_PLACE, after.toJson())
    }

    var setupTileAdded: Boolean
        get() = StoredSwitch.parse(db.find(Fixed.SETUP_TILE_ADDED)).isOn
        set(v) = db.save(Fixed.SETUP_TILE_ADDED, if (v) "1" else "0")

    fun isStepSkipped(step: SetupStep) = StoredSwitch.parse(db.find(Family.SETUP_SKIP.toKey(step.key))).isOn
    fun skipStep(step: SetupStep) = db.save(Family.SETUP_SKIP.toKey(step.key), "1")


    fun saveRelayChoice(proposal: receptor.core.connection.RelayProposal?) {
        if (proposal == null) db.delete(Fixed.RELAY_CHOICE) else db.save(Fixed.RELAY_CHOICE, proposal.toStored())
    }

    fun parseRelayChoice() = receptor.core.connection.RelayChoice.parseStored(
        db.find(Fixed.RELAY_CHOICE),
        BuildConfig.RELAY_NARROW_KEY,
        BrokerLog::recordFailure,
    )

    var hostedControl: String
        get() = db.find(Fixed.HOSTED_CONTROL) ?: ""
        set(v) = db.save(Fixed.HOSTED_CONTROL, v)
    var hostedKind: String
        get() = db.find(Fixed.HOSTED_KIND) ?: ""
        set(v) = db.save(Fixed.HOSTED_KIND, v)
    var gatewayUrl: String
        get() = db.find(Fixed.GATEWAY_URL) ?: ""
        set(v) = db.save(Fixed.GATEWAY_URL, v)
    var gatewayAccount: GatewayAccount?
        get() = GatewayAccount.parse(db.find(Fixed.GATEWAY_ACCOUNT))
        set(account) {
            if (account == null) db.delete(Fixed.GATEWAY_ACCOUNT)
            else db.save(Fixed.GATEWAY_ACCOUNT, account.value)
        }

    var gatewaySignIn: GatewaySignIn
        get() = GatewaySignIn.parseStored(db.find(Fixed.GATEWAY_SIGN_IN)) { BrokerLog.recordFailure(it) }
        set(v) = db.save(Fixed.GATEWAY_SIGN_IN, v.toStored())

    private val isSigningIn: Boolean get() = gatewaySignIn.let { it is GatewaySignIn.Started || it is GatewaySignIn.Confirming }

    fun findDirectOrigin() = receptor.core.connection.PublicOrigin.findDirect(db.find(Fixed.DIRECT_ORIGIN), BrokerLog::recordFailure)

    internal fun saveDirectOrigin(origin: receptor.core.connection.PublicOrigin?) =
        db.save(Fixed.DIRECT_ORIGIN, origin?.base.orEmpty())

    fun parseHostedKind(): HostedKind = HostedKind.parse(hostedKind, gatewayUrl, BrokerLog::recordFailure)
    var hostedUrl: String
        get() = db.find(Fixed.HOSTED_URL) ?: ""
        set(v) = db.save(Fixed.HOSTED_URL, v)
    var hostedGiveUpAsk: HostedGiveUpAsk?
        get() = HostedGiveUpAsk.parse(db.find(Fixed.HOSTED_GIVE_UP_REQUEST))
        set(v) = db.save(Fixed.HOSTED_GIVE_UP_REQUEST, v?.toStored().orEmpty())
    fun findUpdateFeedCheck(): UpdateFeedCheck? = UpdateFeedCheck.parseStored(db.find(Fixed.UPDATE_FEED_CHECK)) { BrokerLog.recordFailure(it) }
    fun saveUpdateFeedCheck(check: UpdateFeedCheck) = db.save(Fixed.UPDATE_FEED_CHECK, check.toStored())
    var hostedGiveUpSeenAtMs: Long?
        get() = db.find(Fixed.HOSTED_GIVE_UP_SEEN_AT)?.toLongOrNull()
        set(v) = db.save(Fixed.HOSTED_GIVE_UP_SEEN_AT, v?.toString().orEmpty())

    fun traffic(path: TrafficPath): Long = StoredTraffic.parse(db.find(Family.TRAFFIC.toKey(path.key))) {
        BrokerLog.recordFailure(it)
    }.toEpochMillis()
    fun setTraffic(path: TrafficPath, at: Long) { if (at > traffic(path)) db.save(Family.TRAFFIC.toKey(path.key), at.toString()) }
}

internal fun upgradeCamera(db: SQLiteDatabase) {
    val camera = AbilityId.CAMERA
    val risk = Family.RISK.toKey(camera.key)
    val shared = db.findStored(Family.ABILITY.toKey(camera.key))
    val risky = db.findStored(risk)
    db.rawQuery("SELECT id FROM connections", null).use { rows ->
        while (rows.moveToNext()) {
            val id = rows.getString(0)
            val agent = Family.AGENT.toKey(id)
            val grant = StoredKey.AgentAbility(id, camera)
            val before = db.findStored(agent)
            val after = before?.let(::withoutCameraRisk)
            if (after != null && after != before) db.saveStored(agent, after)
            if (!keepsCamera(shared, risky, db.findStored(grant), after)) db.deleteStored(grant)
        }
    }
    db.deleteStored(risk)
}
