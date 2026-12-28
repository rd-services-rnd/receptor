package app.receptor.broker.notify

import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import app.receptor.broker.storage.Db
import receptor.core.abilities.AbilityId
import receptor.core.prefs.StoredKey.Fixed
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import receptor.core.ReceptorJson
import receptor.core.prefs.NoticeKind
import receptor.core.prefs.StoredNoticeList

class Notices(private val app: BrokerApp, private val database: Db = app.db) {

    @Serializable
    data class Notice(
        val key: String,
        val kind: NoticeKind,
        val connectionId: String = "",
        val subject: String = "",
        val text: String = "",
        val at: Long,
    )

    private fun load(): List<Notice> = StoredNoticeList.parse(database.find(Fixed.NOTICES), Notice.serializer()) {
        BrokerLog.recordFailure(it)
    }

    private fun save(list: List<Notice>) =
        database.save(Fixed.NOTICES, ReceptorJson.encodeToString(ListSerializer(Notice.serializer()), list.takeLast(MAX)))

    @Synchronized
    fun add(n: Notice) {
        save(load().filter { it.key != n.key } + n)
        app.changed()
    }

    fun dismiss(key: String) = dismiss(setOf(key))

    @Synchronized
    fun dismiss(keys: Set<String>) {
        save(load().filter { it.key !in keys })
        app.changed()
    }

    @Synchronized
    fun replaceModulesOffWithOther(otherByPackage: Map<String, String>) {
        val current = otherByPackage.map { (packageName, other) ->
            Notice(toOffWithOtherKey(packageName), NoticeKind.Known.MODULE_OFF_WITH_OTHER, subject = packageName, text = other, at = System.currentTimeMillis())
        }
        save(load().filter { it.kind != NoticeKind.Known.MODULE_OFF_WITH_OTHER } + current)
    }

    fun listModulesOffWithOther(): Map<String, String> =
        load().filter { it.kind == NoticeKind.Known.MODULE_OFF_WITH_OTHER }.associate { it.subject to it.text }

    fun dismissModuleOffWithOther(packageName: String) = dismiss(toOffWithOtherKey(packageName))

    fun addUsageLimit(detail: String) =
        add(Notice(USAGE_LIMIT_KEY, NoticeKind.Known.USAGE_LIMIT, text = detail, at = System.currentTimeMillis()))

    fun findUsageLimit(): Notice? = load().firstOrNull { it.kind == NoticeKind.Known.USAGE_LIMIT }

    @Synchronized
    fun replaceModuleUpdates(kinds: Map<String, NoticeKind.Known>) {
        val stored = load()
        val current = kinds.map { (packageName, kind) ->
            stored.firstOrNull { it.kind == kind && it.subject == packageName }
                ?: Notice(toModuleKey(packageName), kind, subject = packageName, at = System.currentTimeMillis())
        }
        save(stored.filter { it.kind !in MODULE_UPDATE_KINDS } + current)
    }

    fun listModuleUpdates(): Map<String, NoticeKind> =
        load().filter { it.kind in MODULE_UPDATE_KINDS }.associate { it.subject to it.kind }

    fun dismissModuleUpdates(packageNames: Set<String>) = dismiss(packageNames.map(::toModuleKey).toSet())

    fun all(): List<Notice> {
        val dayAgo = System.currentTimeMillis() - 24 * 3600_000L
        return load().filter { it.kind != NoticeKind.Known.TRIED || it.at > dayAgo }
    }

    fun tried(connectionId: String, abilityId: AbilityId) =
        add(Notice("tried:${abilityId.key}", NoticeKind.Known.TRIED, connectionId, abilityId.key, at = System.currentTimeMillis()))

    @Synchronized
    fun dismissTriedNowOn(isOn: (connectionId: String, ability: String) -> Boolean) =
        dismiss(findTriedNowOn(load(), isOn))

    fun missed(connectionId: String, act: String, askedAtMs: Long) =
        add(Notice("missed:$askedAtMs", NoticeKind.Known.MISSED, connectionId, act, at = askedAtMs))

    private fun toOffWithOtherKey(packageName: String) = "module_off_with_other:$packageName"

    private fun toModuleKey(packageName: String) = "module:$packageName"

    companion object {
        const val MAX = 30
        private const val USAGE_LIMIT_KEY = "usage_limit"
        private val MODULE_UPDATE_KINDS = setOf<NoticeKind>(NoticeKind.Known.MODULE_UPDATED, NoticeKind.Known.MODULE_OFF_AFTER_UPDATE)
    }
}

internal fun findTriedNowOn(notices: List<Notices.Notice>, isOn: (connectionId: String, ability: String) -> Boolean): Set<String> =
    notices.filter { it.kind == NoticeKind.Known.TRIED && isOn(it.connectionId, it.subject) }.map { it.key }.toSet()
