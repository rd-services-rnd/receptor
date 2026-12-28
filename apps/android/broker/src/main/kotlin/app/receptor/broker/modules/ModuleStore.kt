package app.receptor.broker.modules

import app.receptor.broker.BrokerLog
import app.receptor.broker.storage.Db
import app.receptor.broker.storage.AuditedWrites
import receptor.core.modules.ApprovedModule
import receptor.core.modules.ModuleInterface
import receptor.core.modules.ModulePackageName
import receptor.core.prefs.StoredKey.Family
import receptor.core.prefs.StoredModule

internal interface ModuleStore {
    fun find(packageName: String): ApprovedModule?
    fun hasRecord(packageName: String): Boolean
    fun listAll(): List<ApprovedModule>
    fun save(record: ApprovedModule)
    fun listProviders(): Map<ModuleInterface, String>
    fun saveProvider(key: ModuleInterface, packageName: String)
    fun deleteProvider(key: ModuleInterface)
    fun <T> transaction(write: () -> T): T
}

internal class DbModuleStore(private val db: Db, private val auditedWrites: AuditedWrites) : ModuleStore {
    override fun find(packageName: String): ApprovedModule? =
        parseRecord(packageName, db.find(Family.MODULE_RECORD.toKey(packageName)))

    override fun hasRecord(packageName: String): Boolean = db.find(Family.MODULE_RECORD.toKey(packageName)) != null

    override fun listAll(): List<ApprovedModule> =
        db.listByFamily(Family.MODULE_RECORD).mapNotNull { (key, value) -> parseRecord(key, value) }

    private fun parseRecord(key: String, value: String?): ApprovedModule? {
        val record = StoredModule.parse(value, BrokerLog::recordFailure) ?: return null
        if (record.packageName == key) return record
        BrokerLog.recordFailure("Stored module package mismatch")
        return null
    }

    override fun save(record: ApprovedModule) {
        db.save(Family.MODULE_RECORD.toKey(record.packageName), StoredModule.toStored(record))
    }

    override fun listProviders(): Map<ModuleInterface, String> =
        db.listByFamily(Family.MODULE_PROVIDER).mapNotNull { (key, value) ->
            val iface = ModuleInterface.find(key)
            if (iface == null || ModuleInterface.findStandard(iface) == null || !ModulePackageName.isValid(value)) {
                BrokerLog.recordFailure("Invalid stored module provider")
                null
            } else {
                iface to value
            }
        }.toMap()

    override fun saveProvider(key: ModuleInterface, packageName: String) {
        db.save(Family.MODULE_PROVIDER.toKey(key.key), packageName)
    }

    override fun deleteProvider(key: ModuleInterface) {
        db.delete(Family.MODULE_PROVIDER.toKey(key.key))
    }

    override fun <T> transaction(write: () -> T): T = auditedWrites.transaction(write)
}
