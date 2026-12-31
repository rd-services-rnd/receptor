package receptor.core.prefs

import receptor.core.abilities.AbilityId

sealed interface StoredKey {
    val value: String

    enum class Fixed(override val value: String) : StoredKey {
        ALLOW_LIST("allow_list"),
        ALLOWED_SITES("allowed_sites"),
        APPS("apps"),
        BLOCKED_SITES("blocked_sites"),
        CONTROL("control"),
        DENY_LIST("deny_list"),
        DIRECT_ORIGIN("direct_origin"),
        GIVE_UP("give_up"),
        GATEWAY_ACCOUNT("gateway_account"),
        GATEWAY_SIGN_IN("gateway_sign_in"),
        GATEWAY_URL("gateway_url"),
        HOST("host"),
        HOSTED_CONTROL("hosted_control"),
        HOSTED_GIVE_UP_REQUEST("hosted_give_up_request"),
        HOSTED_GIVE_UP_SEEN_AT("hosted_give_up_seen_at"),
        HOSTED_KIND("hosted_kind"),
        HOSTED_URL("hosted_url"),
        ID("id"),
        KILLED("killed"),
        LAST_OPENED("last_opened"),
        LOG_CHECK("log_check"),
        NOTICES("notices"),
        OWNER_NAME("owner_name"),
        PAUSED_AT("paused_at"),
        PAUSED_FROM("paused_from"),
        PERMISSION_REQUESTS("permission_requests"),
        PHOTO_SEARCH_SUBJECT("photo_search_subject"),
        PHOTO_SEARCH_TEXT("photo_search_text"),
        PHOTO_SEARCH_PENDING_DELETE("photo_search_pending_delete"),
        PROBLEMS("problems"),
        RELAY_CHOICE("relay_choice"),
        REMOTE_SEQ("remote_seq"),
        SANDBOX_PREPARATION_TRACKED("sandbox_preparation_imported"),
        SECRET("secret"),
        TERMS_ACCEPTED("terms_accepted"),
        SETUP_DONE("setup_done"),
        SETUP_PLACE("setup_place"),
        SETUP_TILE_ADDED("setup_tile_added"),
        SHARED_FILES("shared_files"),
        TAILNET_NAME("tailnet_name"),
        UNLOCK_PIN("unlock_pin"),
        UPDATE_FEED_CHECK("update_feed_check"),
        WAKE_AND_ASK("wake_and_ask"),
    }

    enum class Replaced(override val value: String) : StoredKey {
        CONNECTING_ON_COMPUTER("connecting_on_computer"),
        FIRST_QUESTION("first_question"),
        GATEWAY_SIGN_IN_RETURN("gateway_sign_in_return"),
    }

    enum class Family(val prefix: String) {
        ABILITY("ability_"),
        AGENT("agent_"),
        AGENT_PAUSED("paused_agent_"),
        CHOSEN("chosen_"),
        MODULE_RECORD("module_record_"),
        MODULE_PROVIDER("module_provider_"),
        RISK("risk_"),
        SANDBOX("sandbox_"),
        SANDBOX_STOP("sandbox_stop_"),
        SANDBOX_KEPT("sandbox_kept_"),
        SANDBOX_LIMIT("sandbox_limit_"),
        SANDBOX_PREPARED("sandbox_prepared_"),
        SANDBOX_RETIRED_AUDIT_OWNER("sandbox_retired_audit_owner_"),
        SETUP_SKIP("setup_skip_"),
        TRACK_EVERY_MS("track_every_ms_"),
        TRAFFIC("traffic_"),
        WIDE_ACCESS("wide_access_");

        fun toKey(id: String): StoredKey = Scoped(prefix + id)
    }

    data class RelaySequence(val digest: String) : StoredKey {
        override val value: String get() = "remote_seq_$digest"
    }

    data class AgentAbility(val connectionId: String, val ability: AbilityId) : StoredKey {
        override val value: String get() = "agent_ability:$connectionId:${ability.key}"
    }

    enum class Store(val value: String) {
        SETTINGS("settings"),
        HOSTED("hosted"),
    }

    private class Scoped(override val value: String) : StoredKey
}
