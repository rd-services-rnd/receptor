package app.receptor.broker.activity

import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.remote.RelaySelection
import app.receptor.broker.risk.Risks
import app.receptor.broker.notify.buildUsageNotice
import app.receptor.broker.apps.toText
import androidx.annotation.StringRes
import app.receptor.broker.activity.ActivityFeed.Kind
import app.receptor.broker.activity.ActivityFeed.Line
import app.receptor.broker.modules.toReasonText
import app.receptor.broker.ui.getCountedString
import app.receptor.broker.ui.getStringWithArgs
import receptor.core.apps.AppLabels.Fallback
import receptor.core.audit.AgentAuditDetail
import receptor.core.audit.AppRemoval
import receptor.core.audit.AuditAction
import receptor.core.audit.AuditActor
import receptor.core.audit.AuditEntry
import receptor.core.audit.ShownSystemAction
import receptor.core.audit.SignInDetail
import receptor.core.audit.SignInRefusal
import receptor.core.audit.TokenRefusal
import receptor.core.audit.StoredAuditDetail
import receptor.core.gateway.GatewaySignIn
import app.receptor.broker.ui.clock
import receptor.core.modules.ModuleOffReason
import receptor.core.policy.ModeText
import receptor.core.policy.PausedBy
import receptor.core.remote.RemoteNarrowing

class OwnerAndReceptorLines(private val app: BrokerApp) {
    private fun asked(title: String): String {
        val wants = title.substringAfter(" wants to ", "")
        return when {
            wants.isNotEmpty() -> app.getString(R.string.feed_asked_to, wants)
            title.startsWith("Let ") && title.endsWith(" act?") -> app.getString(R.string.feed_asked_to_act)
            title.startsWith("Connect ") && title.endsWith(" to this phone?") -> app.getString(R.string.feed_asked_to_connect)
            title.startsWith("Let agents work in ") -> app.getString(R.string.feed_asked_to_work_in, title.removePrefix("Let agents work in ").removeSuffix("?"))
            title.startsWith("Update") -> app.getString(R.string.feed_asked_to_update)
            else -> app.getString(R.string.feed_asked_title, title)
        }
    }

    fun ownerLine(e: AuditEntry, json: StoredAuditDetail, names: Map<String, String>): Line? {
        fun s(k: String) = json.findPrimitiveContent(k)
        val sentence = when (val action = AuditAction.find(e.action)) {
            AuditAction.CONFIRM -> {
                val conn = s("connection").orEmpty()
                val title = s("title") ?: e.detail
                val answer = when {
                    e.outcome.startsWith("approved") -> app.getString(R.string.feed_you_approved)
                    e.outcome == "no answer" -> app.getString(R.string.feed_no_answer)
                    e.outcome == "paused" -> app.getString(R.string.feed_ended_when_paused)
                    else -> app.getString(R.string.feed_you_said_no)
                }
                val sentence = s("act")?.let { app.getString(R.string.feed_asked_to, it.replaceFirstChar { c -> c.lowercase() }) } ?: asked(title)
                return Line(Kind.ASKED, e.ts, conn.ifEmpty { AuditActor.OWNER }, names[conn] ?: app.getString(R.string.feed_a_connection), sentence, answer,
                    command = s("cmd"), seq = e.seq, worthALook = !e.outcome.startsWith("approved"), callId = s("call"))
            }
            AuditAction.SIGNIN -> app.getString(toSignInSentence(e.outcome), SignInDetail.toAgentName(e.detail), SignInDetail.findMode(e.detail)?.let(ModeText::toTitle).orEmpty())
            AuditAction.ACCESS_PAUSE -> toPausedReceptorLine(PausedBy.toPausedBy(e.detail))
            AuditAction.ACCESS_RESUME -> app.getString(R.string.feed_resumed)
            AuditAction.REVOKE -> app.getString(R.string.feed_disconnected, e.detail.substringBefore(" ("))
            AuditAction.FILES_ENDED -> app.getString(R.string.feed_file_link_ended, e.detail)
            AuditAction.DISCONNECT_ALL -> app.getString(R.string.feed_disconnected_everything)
            AuditAction.AGENT_PAUSE, AuditAction.REMOTE_PAUSE_AGENT -> when (e.outcome) {
                RemoteNarrowing.NO_SUCH_CONNECTION_OUTCOME -> app.getString(R.string.feed_dashboard_no_such_connection)
                else -> app.getString(R.string.feed_paused_agent, e.detail)
            }
            AuditAction.AGENT_RESUME -> app.getString(R.string.feed_resumed_agent, e.detail)
            AuditAction.REMOTE_PAUSE -> toPausedReceptorLine(PausedBy.OwnerFrom(e.detail))
            AuditAction.REMOTE_REVOKE -> when (e.outcome) {
                RemoteNarrowing.NO_SUCH_CONNECTION_OUTCOME -> app.getString(R.string.feed_dashboard_no_such_connection)
                else -> app.getString(R.string.feed_disconnected_from_dashboard, e.detail.substringBefore(" ("))
            }
            AuditAction.REMOTE_DISCONNECT_ALL -> app.getString(R.string.feed_disconnected_everything_from_dashboard)
            AuditAction.HOSTED_GIVE_UP -> app.getString(R.string.feed_gave_up_address)
            AuditAction.ACCESS_KEY_CREATED -> app.getString(R.string.key_created, e.detail)
            AuditAction.WEB_ADDRESS_SET -> app.getString(R.string.web_saved, e.detail)
            AuditAction.WEB_ADDRESS_REMOVED -> app.getString(R.string.web_removed, e.detail)
            AuditAction.GATEWAY_SIGN_IN -> when (e.outcome) {
                RelaySelection.SELECTED -> app.getString(R.string.relay_selected, e.detail)
                GatewaySignIn.DECLINED_OUTCOME -> app.getString(R.string.feed_didnt_link_phone_to_account, e.detail)
                else -> app.getString(R.string.feed_linked_phone_to_account, e.detail)
            }
            AuditAction.FILES_REQUEST -> app.getString(R.string.feed_declined_file_request, e.detail)
            AuditAction.PERMS_REQUEST -> AgentAuditDetail.find(e.detail)?.let { app.getString(R.string.feed_declined_permission_request, it.subject, it.agentName) } ?: e.detail
            AuditAction.FILES_SHARE_APPROVED -> SharedFileLines.toApprovedLine(e.detail, app::getStringWithArgs)
            AuditAction.FILES_SHARE_ON -> SharedFileLines.toItemLine(isOn = true, e.detail, app::getStringWithArgs)
            AuditAction.FILES_SHARE_OFF -> SharedFileLines.toItemLine(isOn = false, e.detail, app::getStringWithArgs)
            AuditAction.PHOTOS_SHARE_ON -> app.resources.getCountedString(R.string.feed_photos_added_one, R.string.feed_photos_added_other, e.detail.toIntOrNull() ?: 0, e.detail)
            AuditAction.PHOTOS_SHARE_OFF -> app.resources.getCountedString(R.string.feed_photos_removed_one, R.string.feed_photos_removed_other, e.detail.toIntOrNull() ?: 0, e.detail)
            AuditAction.TRIGGER_REMOVE -> app.getString(R.string.feed_deleted_trigger, e.detail)
            AuditAction.ALLOWLIST_ADD -> app.getString(R.string.feed_added_to_people, e.detail.substringBefore(" +").substringBefore(" 0"))
            AuditAction.ALLOWLIST_REMOVE -> app.getString(R.string.feed_removed_from_people, e.detail.substringBefore(" +").substringBefore(" 0"))
            AuditAction.DENYLIST_ADD -> app.getString(R.string.feed_hid, app.labels.readOrUsePackageName(e.detail, Fallback.ANY_FAILURE))
            AuditAction.DENYLIST_REMOVE -> app.getString(R.string.feed_showed_to_agents, app.labels.readOrUsePackageName(e.detail, Fallback.ANY_FAILURE))
            AuditAction.APP_ALLOW -> when (e.outcome) {
                "approved" -> app.getString(R.string.feed_allowed, e.detail.substringBefore(" ("))
                "declined" -> app.getString(R.string.feed_didnt_allow, e.detail.substringBefore(" ("))
                else -> app.getString(R.string.feed_didnt_answer_about, e.detail.substringBefore(" ("))
            }
            AuditAction.APP_ACCESS -> e.detail
            AuditAction.APP_REMOVE -> app.getString(AppRemoval.toAppRemoval(e.outcome).toText().line, e.detail)
            AuditAction.ABILITY_ON -> ActivitySettingLines.toAbilityLine(isOn = true, e.detail, app::getStringWithArgs)
            AuditAction.ABILITY_OFF -> ActivitySettingLines.toAbilityLine(isOn = false, e.detail, app::getStringWithArgs)
            AuditAction.MODULE_ON -> toModuleLine(R.string.feed_module_on, e.detail)
            AuditAction.MODULE_OFF -> toModuleLine(R.string.feed_module_off, ModuleOffReason.findPackage(e.detail))
            AuditAction.UNLOCK_PIN_MOVED -> app.getString(R.string.feed_unlock_pin_moved)
            AuditAction.UNLOCK_PIN_FORGOTTEN -> app.getString(R.string.feed_unlock_pin_removed)
            AuditAction.APP_PIN_FORGOTTEN -> ActivitySettingLines.toRemovedAppPinLine(e.detail, app::getStringWithArgs)
            AuditAction.APP_PIN_MOVED -> app.getString(R.string.feed_app_pin_moved)
            AuditAction.RISK_ON -> ActivitySettingLines.toRiskLine(isOn = true, e.detail, Risks::titleOf, app::getStringWithArgs)
            AuditAction.RISK_OFF -> ActivitySettingLines.toRiskLine(isOn = false, e.detail, Risks::titleOf, app::getStringWithArgs)
            AuditAction.ASKING_OFF -> app.getString(R.string.feed_stopped_asking, e.detail)
            AuditAction.ASKING_ON -> app.getString(R.string.feed_asking_again, e.detail)
            AuditAction.MODE_SET -> ActivitySettingLines.toModeLine(e.detail, app::getStringWithArgs)
            AuditAction.CONNECTION_RENAME -> app.getString(R.string.feed_renamed, e.detail)
            AuditAction.SANDBOX_DELETE -> {
                val label = if (e.outcome == "requested") R.string.feed_sandbox_removal_requested else R.string.feed_deleted_sandbox
                app.getString(label, e.detail.substringBeforeLast(": "))
            }
            AuditAction.SANDBOX_LIMIT -> app.getString(R.string.feed_sandbox_limit, e.detail)
            AuditAction.SITE_ALLOW -> app.getString(R.string.feed_site_allowed, e.detail)
            AuditAction.SITE_REMOVE -> app.getString(R.string.feed_site_removed, e.detail)
            AuditAction.SITE_BLOCK -> app.getString(R.string.feed_site_blocked, e.detail)
            AuditAction.SITE_UNBLOCK -> app.getString(R.string.feed_site_unblocked, e.detail)
            AuditAction.UNDO -> e.detail
            else -> SharedFileLines.findPhotoSearchLine(action, e.detail, app::getStringWithArgs) ?: return null
        }
        return Line(Kind.YOU, e.ts, AuditActor.OWNER, app.getString(R.string.feed_you), sentence, seq = e.seq)
    }

    private fun toModuleLine(@StringRes line: Int, packageName: String): String = ActivitySettingLines.toModuleLine(
        line, packageName, { app.labels.readOrUsePackageName(it, Fallback.ANY_FAILURE) }, app::getStringWithArgs,
    )

    private fun toPausedReceptorLine(pausedBy: PausedBy): String =
        app.getString(R.string.feed_paused_receptor, toPausePlaceText(pausedBy, app::getStringWithArgs))

    private fun signInRefusalLine(e: AuditEntry, who: String): Line? {
        val refusal = SignInRefusal.find(e.detail) ?: return null
        return Line(Kind.RECEPTOR, e.ts, "system", who, app.getString(R.string.feed_signin_refused, refusal.client), toOwnerReason(refusal.cause), seq = e.seq, worthALook = true)
    }

    private fun toOwnerReason(cause: SignInRefusal.Cause): String? = when (cause) {
        SignInRefusal.Cause.REUSED -> app.getString(R.string.feed_signin_reused)
        SignInRefusal.Cause.ENDED -> app.getString(R.string.feed_signin_ended)
        SignInRefusal.Cause.UNFINISHED -> app.getString(R.string.feed_signin_unfinished)
        SignInRefusal.Cause.OTHER_ADDRESS -> app.getString(R.string.feed_refused_other_address)
        SignInRefusal.Cause.UNEXPLAINED -> null
    }

    private fun tokenRefusalLine(e: AuditEntry, who: String): Line? {
        val (sentence, reason) = when (val refusal = TokenRefusal.find(e.detail, e.outcome) ?: return null) {
            TokenRefusal.UnknownToken -> app.getString(R.string.feed_token_refused_unknown) to app.getString(R.string.feed_token_refused_unknown_reason)
            is TokenRefusal.OtherAddress -> app.getString(R.string.feed_token_refused_from, refusal.client) to app.getString(R.string.feed_refused_other_address)
        }
        return Line(Kind.RECEPTOR, e.ts, "system", who, sentence, reason, seq = e.seq, worthALook = true)
    }

    fun systemLine(e: AuditEntry, who: String): Line? {
        val sentence = when (ShownSystemAction.find(e) ?: return null) {
            ShownSystemAction.UPDATE_DONE -> return Line(Kind.RECEPTOR, e.ts, "system", who, app.getString(R.string.feed_updated_to, e.detail.substringBefore(" · ")),
                e.detail.substringAfter(" · ", "").takeIf { it.isNotEmpty() }?.replaceFirstChar { it.uppercase() }, seq = e.seq)
            ShownSystemAction.TRIGGER_FIRE -> app.getString(R.string.feed_ran_trigger, e.detail.substringBefore(" ("))
            ShownSystemAction.FILES_ENDED -> app.getString(R.string.feed_files_ended, e.detail)
            ShownSystemAction.FILES_DOWNLOAD_HELD -> app.getString(R.string.feed_download_held, e.detail)
            ShownSystemAction.HOSTED_GIVE_UP -> return Line(Kind.RECEPTOR, e.ts, "system", who, app.getString(R.string.feed_address_given_up_not_by_you),
                seq = e.seq, worthALook = true)
            ShownSystemAction.MODULE_OFF -> return Line(
                Kind.RECEPTOR, e.ts, AuditActor.SYSTEM, who, toModuleLine(R.string.feed_module_off, ModuleOffReason.findPackage(e.detail)),
                ModuleOffReason.find(e.detail)?.let { app.getString(it.toReasonText()) }, seq = e.seq, worthALook = true,
            )
            ShownSystemAction.RISK_OFF -> return Line(
                Kind.RECEPTOR, e.ts, AuditActor.SYSTEM, who,
                ActivitySettingLines.toRiskLine(isOn = false, e.detail, Risks::titleOf, app::getStringWithArgs), seq = e.seq, worthALook = true,
            )
            ShownSystemAction.MODULE_BLOCKED -> return Line(
                Kind.RECEPTOR, e.ts, AuditActor.SYSTEM, who, toModuleLine(R.string.feed_module_blocked, e.detail),
                seq = e.seq, worthALook = true,
            )
            ShownSystemAction.SHELL_LATE_HEARTBEAT -> return Line(Kind.RECEPTOR, e.ts, "system", who, app.getString(R.string.feed_shell_still_running), seq = e.seq, worthALook = true)
            ShownSystemAction.SIGNIN_ENDED -> app.getString(R.string.connections_signed_out)
            ShownSystemAction.SIGNIN_REFUSED -> app.getString(R.string.feed_signin_blocked)
            ShownSystemAction.SIGNIN_TOKEN -> return signInRefusalLine(e, who)
            ShownSystemAction.TOKEN_REFUSED -> return tokenRefusalLine(e, who)
            ShownSystemAction.GATEWAY_USAGE_LIMIT -> {
                val notice = buildUsageNotice(e.detail, e.ts, { clock(app, it) }, app::getStringWithArgs)
                return Line(Kind.RECEPTOR, e.ts, AuditActor.SYSTEM, who, notice.title, notice.body, seq = e.seq)
            }
        }
        return Line(Kind.RECEPTOR, e.ts, "system", who, sentence, seq = e.seq)
    }
}
