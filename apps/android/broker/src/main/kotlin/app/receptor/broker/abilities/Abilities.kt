package app.receptor.broker.abilities

import app.receptor.uikit.R as KitR
import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import app.receptor.broker.NotifListener
import app.receptor.broker.R
import app.receptor.broker.events.EventsList
import app.receptor.broker.events.EventsWait
import app.receptor.broker.events.TriggerAdd
import app.receptor.broker.health.HealthRecordTypes
import app.receptor.broker.phone.ContentQuery
import app.receptor.broker.phone.TextsAccess
import app.receptor.broker.phone.hasUsageAccess
import app.receptor.broker.storage.Prefs
import receptor.core.abilities.AbilityAccess
import receptor.core.abilities.AbilityChoice
import receptor.core.abilities.AbilityId
import receptor.core.abilities.AbilityStatus
import receptor.core.abilities.AskablePermissions
import receptor.core.abilities.GrantKind
import receptor.core.abilities.GrantPart
import receptor.core.abilities.GrantPlanner
import receptor.core.abilities.GrantStep
import receptor.core.abilities.NextGrant
import receptor.core.abilities.PartGrant
import receptor.core.abilities.PartKind
import receptor.core.abilities.PermissionRequestText
import android.Manifest
import android.app.AppOpsManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.annotation.StringRes
import receptor.core.cli.Call
import receptor.core.cli.CommandFailure
import receptor.core.cli.Tier
import receptor.core.features.Features
import receptor.core.features.Feature
import receptor.core.shared.FilesList
import receptor.core.shared.FilesRead
import receptor.core.shared.FilesRequest
import receptor.core.shared.PhotosGet
import receptor.core.shared.PhotosSearch
import receptor.core.shared.PhotosSheet
import receptor.core.events.EventKind

object Abilities {

    enum class Special { NOTIFICATION_ACCESS, ACCESSIBILITY, USAGE, HEALTH, ALL_FILES }

    data class Part(
        @StringRes val name: Int,
        val permissions: List<String> = emptyList(),
        val special: Special? = null,
        val shell: Boolean = false,
        val isOptional: Boolean = false,
        val feature: Feature? = null,
        val isForChanges: Boolean = false,
    )

    data class Ability(
        val id: AbilityId,
        val name: String,
        @StringRes val title: Int,
        @StringRes val line: Int,
        val icon: Int,
        val parts: List<Part>,
        @StringRes val reads: Int,
        @StringRes val shares: Int,
        @StringRes val acts: Int? = null,
        @StringRes val asks: Int? = null,
        @StringRes val shortTitle: Int = title,
        @StringRes val cannotAct: Int? = null,
    )

    private val everyAbility = listOf(
        Ability(AbilityId.NOTIFICATIONS, "Notifications", R.string.abilities_notifications_title, R.string.abilities_notifications_line, R.drawable.ic_notifications,
            listOf(Part(R.string.abilities_part_notification_access, special = Special.NOTIFICATION_ACCESS)),
            reads = R.string.abilities_notifications_reads, shares = R.string.abilities_notifications_shares, acts = R.string.abilities_notifications_acts, asks = R.string.abilities_notifications_asks),
        Ability(AbilityId.SCREEN, "Screen", R.string.abilities_screen_title, R.string.abilities_screen_line, R.drawable.ic_mobile,
            listOf(Part(R.string.abilities_part_accessibility, special = Special.ACCESSIBILITY, feature = Feature.SCREEN_CONTROL)),
            reads = R.string.abilities_screen_reads, shares = R.string.abilities_screen_shares, acts = R.string.abilities_screen_acts),
        Ability(AbilityId.HEALTH, "Health", R.string.abilities_health_title, R.string.abilities_health_line, R.drawable.ic_favorite,
            listOf(Part(R.string.abilities_part_health_connect, special = Special.HEALTH)),
            reads = R.string.abilities_health_reads, shares = R.string.abilities_health_shares, acts = R.string.abilities_health_acts),
        Ability(AbilityId.LOCATION, "Location", R.string.abilities_location_title, R.string.abilities_location_line, R.drawable.ic_location_on,
            listOf(
                Part(R.string.abilities_part_precise_location, listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)),
            ),
            reads = R.string.abilities_location_reads, shares = R.string.abilities_location_shares),
        Ability(AbilityId.MESSAGES, "Calls", R.string.abilities_messages_title, R.string.abilities_messages_line, R.drawable.ic_call,
            listOf(
                Part(R.string.abilities_part_text_messages, TextsAccess.READ_PERMISSIONS, feature = Feature.TEXT_MESSAGES),
                Part(R.string.abilities_part_sending_texts, TextsAccess.SEND_PERMISSIONS, feature = Feature.TEXT_MESSAGES, isForChanges = true),
                Part(R.string.abilities_part_phone, listOf(Manifest.permission.READ_PHONE_STATE, Manifest.permission.CALL_PHONE, Manifest.permission.ANSWER_PHONE_CALLS)),
            ),
            reads = R.string.abilities_messages_reads, shares = R.string.abilities_messages_shares, acts = R.string.abilities_messages_acts, asks = R.string.abilities_messages_asks),
        Ability(AbilityId.CONTACTS, "Contacts and calendar", R.string.abilities_contacts_title, R.string.abilities_contacts_line, R.drawable.ic_contacts,
            listOf(
                Part(R.string.abilities_part_contacts, listOf(Manifest.permission.READ_CONTACTS)),
                Part(R.string.abilities_part_calendar, listOf(Manifest.permission.READ_CALENDAR)),
                Part(R.string.abilities_part_change_contacts, listOf(Manifest.permission.WRITE_CONTACTS), isOptional = true, isForChanges = true),
                Part(R.string.abilities_part_change_events, listOf(Manifest.permission.WRITE_CALENDAR), isOptional = true, isForChanges = true),
            ),
            reads = R.string.abilities_contacts_reads, shares = R.string.abilities_contacts_shares, asks = R.string.abilities_contacts_asks, shortTitle = R.string.abilities_contacts_short_title),
        Ability(AbilityId.FILES, "Photos and files", R.string.abilities_files_title, R.string.abilities_files_line, R.drawable.ic_folder,
            listOf(
                Part(R.string.abilities_part_photos_videos, listOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO), shell = true, feature = Feature.CODE),
                Part(R.string.abilities_part_music_audio, listOf(Manifest.permission.READ_MEDIA_AUDIO), shell = true, feature = Feature.CODE),
                Part(R.string.abilities_part_all_files, special = Special.ALL_FILES, shell = true, isOptional = true, feature = Feature.CODE),
            ),
            reads = R.string.abilities_files_reads, shares = R.string.abilities_files_shares, asks = R.string.abilities_files_asks),
        Ability(AbilityId.USAGE, "App usage", R.string.abilities_usage_title, R.string.abilities_usage_line, R.drawable.ic_bar_chart,
            listOf(Part(R.string.abilities_part_usage_access, special = Special.USAGE)),
            reads = R.string.abilities_usage_reads, shares = R.string.abilities_usage_shares),
        Ability(AbilityId.SENSORS, "Sensors and devices", R.string.abilities_sensors_title, R.string.abilities_sensors_line, R.drawable.ic_sensors,
            listOf(
                Part(R.string.abilities_part_physical_activity, listOf(Manifest.permission.ACTIVITY_RECOGNITION)),
                Part(R.string.abilities_part_body_sensors, listOf(Manifest.permission.BODY_SENSORS)),
                Part(R.string.abilities_part_nearby_devices, listOf(Manifest.permission.BLUETOOTH_CONNECT)),
            ),
            reads = R.string.abilities_sensors_reads, shares = R.string.abilities_sensors_shares),
        Ability(AbilityId.AGENT_NOTIFICATIONS, "Agent notifications", R.string.agent_messages_title, R.string.agent_messages_line, R.drawable.ic_notifications,
            listOf(Part(R.string.agent_messages_permission, listOf(Manifest.permission.POST_NOTIFICATIONS))),
            reads = R.string.agent_messages_reads, shares = R.string.agent_messages_shares, acts = R.string.agent_messages_acts, cannotAct = R.string.agent_messages_cannot_post),
        Ability(AbilityId.CAMERA, "Camera", R.string.camera_title, R.string.camera_line, R.drawable.ic_camera,
            listOf(Part(R.string.camera_title, listOf(Manifest.permission.CAMERA))),
            reads = R.string.camera_reads, shares = R.string.camera_shares, cannotAct = R.string.camera_cannot_take),
        Ability(AbilityId.PLAYBACK, "Playback", R.string.playback_title, R.string.playback_line, KitR.drawable.ic_tune,
            listOf(Part(R.string.abilities_part_notification_access, special = Special.NOTIFICATION_ACCESS)),
            reads = R.string.playback_reads, shares = R.string.playback_shares, acts = R.string.playback_acts),
    )

    fun listFor(features: Features): List<Ability> =
        everyAbility.map { ability ->
            val parts = ability.parts.filter { features.has(it.feature) }
            val available = ability.copy(parts = parts)
            when {
                ability.id == AbilityId.LOCATION && features.has(Feature.PLACES) -> available.copy(
                    line = R.string.abilities_location_history_line,
                    reads = R.string.abilities_location_history_reads,
                    shares = R.string.abilities_location_history_shares,
                )
                ability.id == AbilityId.MESSAGES && features.has(Feature.TEXT_MESSAGES) -> available.copy(
                    name = "Messages",
                    title = R.string.abilities_texts_title,
                    line = R.string.abilities_texts_line,
                    icon = R.drawable.ic_chat,
                    reads = R.string.abilities_texts_reads,
                    shares = R.string.abilities_texts_shares,
                    asks = R.string.abilities_texts_asks,
                    shortTitle = R.string.abilities_texts_title,
                )
                ability.id == AbilityId.FILES && features.has(Feature.CODE) -> available.copy(
                    line = R.string.abilities_files_code_line,
                    reads = R.string.abilities_files_code_reads,
                    shares = R.string.abilities_files_code_shares,
                    asks = R.string.abilities_files_code_asks,
                )
                else -> available
            }
        }.filter { it.parts.isNotEmpty() || it.id == AbilityId.FILES }

    private val addOnFeatures = setOf(Feature.SCREEN_CONTROL, Feature.TEXT_MESSAGES)

    fun comesFromAddOn(ability: Ability): Boolean = ability.parts.any { it.feature in addOnFeatures }

    fun listFor(facts: GrantFacts): List<Ability> = listFor(facts.features)

    fun get(id: AbilityId, features: Features): Ability = listFor(features).first { it.id == id }

    fun find(id: AbilityId, features: Features): Ability? = listFor(features).firstOrNull { it.id == id }

    fun find(key: String?, features: Features): Ability? = AbilityId.find(key)?.let { find(it, features) }

    fun getName(id: AbilityId, features: Features): String =
        (find(id, features) ?: everyAbility.first { it.id == id }).name

    private val ownerRank = AbilityGroup.entries.flatMap { it.ids }.withIndex().associate { it.value to it.index }

    fun toOwnerOrder(abilities: List<Ability>): List<Ability> = abilities.sortedBy { ownerRank.getValue(it.id) }

    fun toGroups(abilities: List<Ability>): Map<AbilityGroup, List<Ability>> =
        toOwnerOrder(abilities).groupBy { AbilityGroup.get(it.id) }

    fun listOwnerOrder(features: Features): List<Ability> = toOwnerOrder(listFor(features))

    data class RestrictedPart(val ability: Ability, val part: Part)

    fun findRestrictedPart(features: Features, kind: GrantKind): RestrictedPart? {
        require(kind.canBeRestricted) { "not a restricted step" }
        return listFor(features).firstNotNullOfOrNull { a -> a.parts.firstOrNull { toKind(it).grantKind == kind }?.let { RestrictedPart(a, it) } }
    }

    enum class StillHeld { NOTHING, BY_RECEPTOR, BY_SHELL, BY_TEXTS }

    fun listHeldParts(a: Ability, granted: List<Boolean>): List<Part> =
        a.parts.zip(granted).filter { (part, isGranted) -> isGranted && part.special != Special.HEALTH }.map { it.first }

    fun toStillHeld(a: Ability, isOn: Boolean, granted: List<Boolean>): StillHeld {
        if (isOn) return StillHeld.NOTHING
        val held = listHeldParts(a, granted)
        return when {
            held.any { it.shell } -> StillHeld.BY_SHELL
            held.any { it.feature == Feature.TEXT_MESSAGES } -> StillHeld.BY_TEXTS
            held.isNotEmpty() -> StillHeld.BY_RECEPTOR
            else -> StillHeld.NOTHING
        }
    }

    fun toKind(part: Part): PartKind = when {
        part.shell && part.special == Special.ALL_FILES -> PartKind.ShellAllFiles
        part.shell -> PartKind.ShellPermissions(part.permissions)
        part.feature == Feature.TEXT_MESSAGES -> PartKind.TextsPermissions(part.permissions)
        else -> when (part.special) {
            Special.NOTIFICATION_ACCESS -> PartKind.NotificationAccess
            Special.ACCESSIBILITY -> PartKind.Accessibility
            Special.USAGE -> PartKind.UsageAccess
            Special.HEALTH -> PartKind.HealthConnect
            Special.ALL_FILES, null ->
                if (Manifest.permission.ACCESS_FINE_LOCATION in part.permissions) PartKind.PreciseLocation(part.permissions)
                else PartKind.RuntimePermissions(part.permissions)
        }
    }

    fun toStep(part: Part, facts: GrantFacts): GrantStep = GrantStep.buildFor(toKind(part), facts.isShellInstalled, facts.sdkLevel)

    fun listPartNames(kind: GrantKind, permissions: List<String>): List<Int> {
        if (permissions.isEmpty()) return emptyList()
        if (kind !in setOf(GrantKind.RUNTIME_PERMISSIONS, GrantKind.SHELL_PERMISSIONS, GrantKind.TEXTS_PERMISSIONS)) return emptyList()
        val wanted = permissions.toSet()
        return toOwnerOrder(everyAbility).flatMap { it.parts }
            .filter { toKind(it).grantKind == kind && AskablePermissions.listForAnyLevel(it.permissions).any { p -> p in wanted } }
            .map { it.name }
            .distinct()
    }

    fun getGrantFacts(app: BrokerApp): GrantFacts = GrantFacts(
        shell = getShellFacts(app),
        health = getHealthFacts(app),
        specialAccessOn = buildSet {
            if (NotifListener.isEnabled(app)) add(Special.NOTIFICATION_ACCESS)
            if (app.screen.isEnabled()) add(Special.ACCESSIBILITY)
            if (hasUsageAccess(app)) add(Special.USAGE)
        },
        permissionsHeld = listHeldPermissions(app),
        sdkLevel = Build.VERSION.SDK_INT,
        features = app.features,
        texts = app.texts.getGrantFacts(),
    )

    private fun getHealthFacts(app: BrokerApp): GrantFacts.HealthFacts {
        val isAvailable = HealthRecordTypes.isAvailable(app)
        return GrantFacts.HealthFacts(isAvailable, app.prefs.chosen(AbilityId.HEALTH), if (isAvailable) listHeldHealthPermissions(app) else emptySet())
    }

    fun listHeldHealthPermissions(app: BrokerApp): Set<String> =
        HealthRecordTypes.requestedPermissions().filter { held(app, it) }.toSet()

    fun listHeldPermissions(app: BrokerApp): Set<String> = listBrokerPermissions(app.features, Build.VERSION.SDK_INT).filter { held(app, it) }.toSet()

    fun toGrants(facts: GrantFacts, a: Ability): List<PartGrant> = a.parts.map { toGrant(facts, it) }

    fun toStatus(facts: GrantFacts, isChosen: Boolean, a: Ability): AbilityStatus =
        AbilityStatus.build(isOnThisPhone(facts, a), isChosen, toGrantParts(facts, a))

    fun state(app: BrokerApp, a: Ability, facts: GrantFacts): AbilityStatus =
        toStatus(facts, app.prefs.isAbilityOn(a.id), a)

    fun listOnThisPhone(facts: GrantFacts): List<Ability> = listFor(facts).filter { isOnThisPhone(facts, it) }

    fun toAccess(facts: GrantFacts, a: Ability): AbilityAccess = AbilityAccess.build(toGrants(facts, a))

    fun listAvailable(facts: GrantFacts): Set<AbilityId> = listOnThisPhone(facts).map { it.id }.toSet()

    fun listAvailable(app: BrokerApp): Set<AbilityId> = listAvailable(getGrantFacts(app))

    fun planGrants(facts: GrantFacts, chosen: Set<AbilityId>): List<GrantStep> =
        GrantPlanner.plan(listChosenGrantParts(facts, chosen), facts.isShellInstalled, facts.sdkLevel)

    fun hasRestrictedPart(id: AbilityId, features: Features): Boolean =
        find(id, features)?.parts.orEmpty().any { toKind(it).grantKind.canBeRestricted }

    fun isCheckingAccess(facts: GrantFacts, chosen: Set<AbilityId>): Boolean =
        GrantPlanner.isChecking(listChosenGrantParts(facts, chosen))

    fun findNextGrant(facts: GrantFacts, id: AbilityId): NextGrant {
        val ability = listFor(facts).find { it.id == id } ?: return NextGrant.Complete
        if (!isOnThisPhone(facts, ability)) return NextGrant.Complete
        return GrantPlanner.next(toGrantParts(facts, ability), facts.isShellInstalled, facts.sdkLevel)
    }

    private fun listChosenGrantParts(facts: GrantFacts, chosen: Set<AbilityId>): List<List<GrantPart>> =
        listFor(facts).filter { isOnThisPhone(facts, it) && it.id in chosen }.map { toGrantParts(facts, it) }

    private fun toGrantParts(facts: GrantFacts, a: Ability): List<GrantPart> = a.parts.map { GrantPart(toKind(it), toGrant(facts, it), it.isOptional, it.isForChanges) }

    fun planGrants(app: BrokerApp): List<GrantStep> = planGrants(getGrantFacts(app), listChosen(app))

    internal fun listChosen(features: Features, isOn: (AbilityId) -> Boolean): Set<AbilityId> =
        listFor(features).map { it.id }.filter(isOn).toSet()

    fun listChosen(app: BrokerApp): Set<AbilityId> = listChosen(app.features, app.prefs::isAbilityOn)

    fun listChosenForAgent(app: BrokerApp, connectionId: String): Set<AbilityId> =
        listChosen(app.features) { toChoice(app.prefs, connectionId, it).isOn }

    internal fun toChoice(prefs: Prefs, connectionId: String, id: AbilityId): AbilityChoice =
        AbilityChoice.build(prefs.isAbilityOn(id), prefs.isAgentAbilityOn(connectionId, id))

    fun listChosenStatuses(facts: GrantFacts, chosen: Set<AbilityId>): List<AbilityStatus> =
        listFor(facts).filter { it.id in chosen }.map { toStatus(facts, isChosen = true, it) }

    fun listNeedingAccess(facts: GrantFacts, chosen: Set<AbilityId>): List<Ability> =
        listFor(facts).filter { toStatus(facts, it.id in chosen, it) == AbilityStatus.NEEDS_ACCESS }

    fun listUnusable(facts: GrantFacts, chosen: Set<AbilityId>): Set<AbilityId> =
        listNeedingAccess(facts, chosen - AbilityId.FILES).map { it.id }.toSet()

    fun findStepBeforeUse(facts: GrantFacts, chosen: Set<AbilityId>, canChange: Boolean = true): GrantStep? {
        val unusable = listUnusable(facts, chosen)
        if (canChange) return planGrants(facts, unusable).firstOrNull()
        val step = GrantPlanner.plan(listChosenGrantParts(facts, unusable).map(GrantPart::listForReading), facts.isShellInstalled, facts.sdkLevel).firstOrNull()
        return if (step?.kind == GrantKind.HEALTH_CONNECT) step.copy(permissions = HealthRecordTypes.readPermissions().toList()) else step
    }

    fun listNeedingAccess(app: BrokerApp): List<Ability> = listNeedingAccess(getGrantFacts(app), listChosen(app))

    fun toAgentLine(facts: GrantFacts, chosen: Set<AbilityId>): String =
        listFor(facts).joinToString(", ") { "${it.name.lowercase()} ${toStatus(facts, it.id in chosen, it).agentWord}" }

    fun listUsable(facts: GrantFacts, chosen: Set<AbilityId>): List<Ability> =
        listFor(facts).filter { toStatus(facts, it.id in chosen, it).isUsable }

    fun onNames(app: BrokerApp): List<String> = listUsable(getGrantFacts(app), listChosen(app)).map { it.name }

    fun toUsableLine(app: BrokerApp, connectionId: String): String = toUsableLine(getGrantFacts(app), listChosenForAgent(app, connectionId))

    fun toUsableLine(facts: GrantFacts, chosen: Set<AbilityId>): String {
        val usable = listUsable(facts, chosen)
        return "Abilities available to you: ${usable.joinToString(", ") { it.name }.ifEmpty { "none" }}.\n${PermissionRequestText.HOW_TO_ASK}"
    }

    fun of(call: Call, features: Features): Ability? {
        val name = call.command.name
        val group = name.substringBefore(' ')
        val id = when (group) {
            "media" -> AbilityId.PLAYBACK
            "cam" -> AbilityId.CAMERA
            "notif" -> if (call.command is receptor.core.cli.NotifPost) AbilityId.AGENT_NOTIFICATIONS else AbilityId.NOTIFICATIONS
            "screen" -> AbilityId.SCREEN
            "app" -> if (name == "app list") null else AbilityId.SCREEN
            "health" -> if (name == "health types") null else AbilityId.HEALTH
            "loc" -> AbilityId.LOCATION
            "sms", "call" -> AbilityId.MESSAGES
            "contacts", "calendar" -> AbilityId.CONTACTS
            "photos", "files" -> if (needsPicks(call)) AbilityId.FILES else null
            "usage" -> AbilityId.USAGE
            "sensor" -> AbilityId.SENSORS
            "content" -> when (val command = call.command) {
                is ContentQuery -> when (val ability = call.arguments(command.arguments).ability) {
                    receptor.core.cli.ContentQueryInput.Ability.None -> null
                    is receptor.core.cli.ContentQueryInput.Ability.Required -> ability.id
                }
                else -> null
            }
            "events", "trigger" -> findEventPattern(call)?.let(EventKind::findOwningAbility)
            else -> null
        } ?: return null
        return listFor(features).firstOrNull { it.id == id }
    }

    private fun needsPicks(call: Call): Boolean = when (val command = call.command) {
        is PhotosSearch, is PhotosSheet, is PhotosGet, is FilesRequest -> true
        is FilesList -> command.readsShared(call)
        is FilesRead -> command.readsShared(call)
        else -> false
    }

    private fun findEventPattern(call: Call): String? = when (val command = call.command) {
        is EventsList -> call.arguments(command.arguments).type
        is EventsWait -> call.arguments(command.arguments).type
        is TriggerAdd -> call.arguments(command.arguments).onText
        else -> null
    }

    fun check(app: BrokerApp, call: Call): CommandFailure? =
        check(call, app.features, { id -> toChoice(app.prefs, call.caller.connectionId, id) }) { id ->
            app.notices.tried(call.caller.connectionId, id)
        }

    fun findPicksRefusal(app: BrokerApp, connectionId: String): CommandFailure? {
        val choice = toChoice(app.prefs, connectionId, AbilityId.FILES)
        if (choice.isOn) return null
        app.notices.tried(connectionId, AbilityId.FILES)
        val agent = app.auth.connection(connectionId)?.name.orEmpty()
        return choice.toRefusal(AbilityId.FILES, getName(AbilityId.FILES, app.features), agent)
    }

    internal fun check(
        call: Call,
        features: Features,
        toChoice: (AbilityId) -> AbilityChoice,
        onAbilityOff: (AbilityId) -> Unit,
    ): CommandFailure? {
        if (call.command.tierFor(call) == Tier.METADATA && call.command !is FilesRequest) return null
        val ability = of(call, features) ?: return null
        val choice = toChoice(ability.id)
        if (!choice.isOn) onAbilityOff(ability.id)
        return choice.toRefusal(ability.id, ability.name, call.caller.clientName)
    }

    private fun listBrokerPermissions(features: Features, sdkLevel: Int): Set<String> =
        (listFor(features).flatMap { a -> a.parts.filterNot { it.shell }.flatMap { toKind(it).listAskablePermissions(sdkLevel) } }).toSet()

    private fun isOnThisPhone(facts: GrantFacts, a: Ability) = a.id != AbilityId.HEALTH || facts.health.isAvailable

    private fun getShellFacts(app: BrokerApp): GrantFacts.ShellFacts {
        if (!app.isRuntimeInstalledWithReceptorKey()) return GrantFacts.ShellFacts.NotInstalled
        return readCodeAccess(app)
    }

    private const val MANAGE_EXTERNAL_STORAGE_OP = "android:manage_external_storage"

    private fun readCodeAccess(app: BrokerApp): GrantFacts.ShellFacts {
        val pkg = BrokerApp.FRONT_SHELL_PACKAGE
        val manager = app.packageManager
        fun held(permission: String) = manager.checkPermission(permission, pkg) == PackageManager.PERMISSION_GRANTED
        val allFiles = BrokerLog.catchAndRecordFailure("Could not check runtime file access") {
            val uid = manager.getPackageUid(pkg, 0)
            val ops = app.getSystemService(AppOpsManager::class.java)
            when (ops.unsafeCheckOpNoThrow(MANAGE_EXTERNAL_STORAGE_OP, uid, pkg)) {
                AppOpsManager.MODE_ALLOWED -> true
                AppOpsManager.MODE_DEFAULT -> held(Manifest.permission.MANAGE_EXTERNAL_STORAGE)
                else -> false
            }
        }.getOrDefault(false)
        return GrantFacts.ShellFacts.Reported(
            hasMedia = held(Manifest.permission.READ_MEDIA_IMAGES) && held(Manifest.permission.READ_MEDIA_VIDEO),
            hasAudio = held(Manifest.permission.READ_MEDIA_AUDIO),
            hasAllFiles = allFiles,
        )
    }

    fun toGrant(facts: GrantFacts, part: Part): PartGrant {
        if (part.shell) return toShellGrant(facts.shell, part)
        if (part.feature == Feature.TEXT_MESSAGES) return toHeldGrant(part.permissions.all { it in facts.texts.permissionsHeld })
        return toHeldGrant(when (val special = part.special) {
            Special.NOTIFICATION_ACCESS, Special.ACCESSIBILITY, Special.USAGE -> special in facts.specialAccessOn
            Special.HEALTH -> facts.health.isAvailable && facts.health.hasAccess
            Special.ALL_FILES, null -> toKind(part).listAskablePermissions(facts.sdkLevel).all { it in facts.permissionsHeld }
        })
    }

    private fun toShellGrant(shell: GrantFacts.ShellFacts, part: Part): PartGrant = when (shell) {
        GrantFacts.ShellFacts.NotInstalled -> PartGrant.MISSING
        GrantFacts.ShellFacts.NoReportYet -> PartGrant.UNKNOWN
        is GrantFacts.ShellFacts.Reported -> toHeldGrant(when {
            part.special == Special.ALL_FILES -> shell.hasAllFiles
            Manifest.permission.READ_MEDIA_AUDIO in part.permissions -> shell.hasAudio
            else -> shell.hasMedia
        })
    }

    private fun toHeldGrant(isHeld: Boolean) = if (isHeld) PartGrant.GRANTED else PartGrant.MISSING

    private fun held(context: Context, p: String) = context.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
}
