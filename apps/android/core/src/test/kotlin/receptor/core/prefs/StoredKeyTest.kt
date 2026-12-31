package receptor.core.prefs

import kotlin.test.Test
import kotlin.test.assertEquals

class StoredKeyTest {
    @Test fun fixedKeysKeepEveryStoredByte() {
        assertEquals(mapOf(
            "ALLOW_LIST" to "allow_list",
            "ALLOWED_SITES" to "allowed_sites",
            "APPS" to "apps",
            "BLOCKED_SITES" to "blocked_sites",
            "CONTROL" to "control",
            "DENY_LIST" to "deny_list",
            "DIRECT_ORIGIN" to "direct_origin",
            "GIVE_UP" to "give_up",
            "GATEWAY_ACCOUNT" to "gateway_account",
            "GATEWAY_SIGN_IN" to "gateway_sign_in",
            "GATEWAY_URL" to "gateway_url",
            "HOST" to "host",
            "HOSTED_CONTROL" to "hosted_control",
            "HOSTED_GIVE_UP_REQUEST" to "hosted_give_up_request",
            "HOSTED_GIVE_UP_SEEN_AT" to "hosted_give_up_seen_at",
            "HOSTED_KIND" to "hosted_kind",
            "HOSTED_URL" to "hosted_url",
            "ID" to "id",
            "KILLED" to "killed",
            "LAST_OPENED" to "last_opened",
            "LOG_CHECK" to "log_check",
            "NOTICES" to "notices",
            "OWNER_NAME" to "owner_name",
            "PAUSED_AT" to "paused_at",
            "PAUSED_FROM" to "paused_from",
            "PHOTO_SEARCH_SUBJECT" to "photo_search_subject",
            "PHOTO_SEARCH_TEXT" to "photo_search_text",
            "PHOTO_SEARCH_PENDING_DELETE" to "photo_search_pending_delete",
            "PROBLEMS" to "problems",
            "RELAY_CHOICE" to "relay_choice",
            "REMOTE_SEQ" to "remote_seq",
            "SANDBOX_PREPARATION_TRACKED" to "sandbox_preparation_imported",
            "SECRET" to "secret",
            "TERMS_ACCEPTED" to "terms_accepted",
            "SETUP_DONE" to "setup_done",
            "SETUP_PLACE" to "setup_place",
            "SETUP_TILE_ADDED" to "setup_tile_added",
            "PERMISSION_REQUESTS" to "permission_requests",
            "SHARED_FILES" to "shared_files",
            "TAILNET_NAME" to "tailnet_name",
            "UNLOCK_PIN" to "unlock_pin",
            "UPDATE_FEED_CHECK" to "update_feed_check",
            "WAKE_AND_ASK" to "wake_and_ask",
        ), StoredKey.Fixed.entries.associate { it.name to it.value })
    }

    @Test fun keysAnUpgradeStepStillReadsKeepTheirNames() {
        assertEquals(mapOf(
            "CONNECTING_ON_COMPUTER" to "connecting_on_computer",
            "FIRST_QUESTION" to "first_question",
            "GATEWAY_SIGN_IN_RETURN" to "gateway_sign_in_return",
        ), StoredKey.Replaced.entries.associate { it.name to it.value })
    }

    @Test fun scopedKeysKeepPrefixesAndOpaqueSuffixes() {
        val expectedPrefixes = mapOf(
            "ABILITY" to "ability_",
            "AGENT" to "agent_",
            "AGENT_PAUSED" to "paused_agent_",
            "CHOSEN" to "chosen_",
            "MODULE_RECORD" to "module_record_",
            "MODULE_PROVIDER" to "module_provider_",
            "RISK" to "risk_",
            "SANDBOX" to "sandbox_",
            "SANDBOX_STOP" to "sandbox_stop_",
            "SANDBOX_KEPT" to "sandbox_kept_",
            "SANDBOX_LIMIT" to "sandbox_limit_",
            "SANDBOX_PREPARED" to "sandbox_prepared_",
            "SANDBOX_RETIRED_AUDIT_OWNER" to "sandbox_retired_audit_owner_",
            "SETUP_SKIP" to "setup_skip_",
            "TRACK_EVERY_MS" to "track_every_ms_",
            "TRAFFIC" to "traffic_",
            "WIDE_ACCESS" to "wide_access_",
        )
        assertEquals(expectedPrefixes.keys, StoredKey.Family.entries.map { it.name }.toSet())
        val suffixes = listOf("", "id", "boundary", "a.b.c", "with space", "名字", "line\nline", "_", "0", "-1")
        for (family in StoredKey.Family.entries) for (suffix in suffixes) {
            assertEquals(expectedPrefixes.getValue(family.name) + suffix, family.toKey(suffix).value)
        }
    }

    @Test fun preferenceFilesKeepTheirNames() {
        assertEquals(mapOf("SETTINGS" to "settings", "HOSTED" to "hosted"), StoredKey.Store.entries.associate { it.name to it.value })
    }
}
