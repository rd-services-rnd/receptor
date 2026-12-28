package app.receptor.broker.gallery

import app.receptor.broker.BrokerLog
import app.receptor.broker.modules.DiscoveredPackage
import app.receptor.broker.modules.DiscoveredService
import app.receptor.broker.modules.InstalledModules
import app.receptor.broker.modules.ModulePackages
import app.receptor.broker.modules.ModuleStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import receptor.core.modules.ApprovedModule
import receptor.core.modules.ModuleInterface
import receptor.core.modules.ModuleProtocol
import receptor.core.toHex

internal object DemoModules {
    private const val RESOURCE_ID = 1
    private val signer = "a".repeat(64)

    private const val SCREEN = """{"version":1,"id":"com.example.screen","interfaces":["screen/1"],"abilities":[
        {"id":"screen","title":"Screen","description":"Agents can use your apps.","interface":"screen/1","tier":"act"}],"switches":[
        {"id":"passwords","interface":"screen/1","title":"Fill password fields","description":"Screen pauses when it detects a password field.","level":"high"},
        {"id":"settings","interface":"screen/1","title":"Tap in Settings, installers and the Play Store","description":"Agents can change phone settings and install apps.","level":"severe"},
        {"id":"permissions","interface":"screen/1","title":"Tap on permission screens","description":"Agents can grant or remove app permissions.","level":"severe"},
        {"id":"self_screens","interface":"screen/1","title":"Read and tap Receptor’s own screens","description":"Agents can change Receptor’s settings.","level":"highest"},
        {"id":"self_approve","interface":"screen/1","title":"Answer its own requests","description":"Agents can answer their own requests.","level":"highest"}]}"""

    private const val CODE = """{"version":1,"id":"com.example.code","interfaces":["code/1"],"abilities":[
        {"id":"code","title":"Code","description":"Agents can run code, each in its own sandbox.","interface":"code/1","tier":"act"}]}"""

    private const val PIN = """{"version":1,"id":"com.example.pin","interfaces":["screen.pin/1"],"requires":["screen/1"],"abilities":[
        {"id":"pin-unlock","title":"PIN Unlock","description":"Agents can unlock your phone and use PINs without seeing them.","interface":"screen.pin/1","tier":"act"}],"switches":[
        {"id":"unlock_pin","interface":"screen.pin/1","title":"Unlock with your PIN","description":"Agents you allow can unlock your phone without asking.","level":"highest"}]}"""

    private val declarations = mapOf("com.example.screen" to SCREEN, "com.example.code" to CODE, "com.example.pin" to PIN)

    fun buildApproved(): InstalledModules {
        val modules = InstalledModules(
            packages = DemoPackages(),
            store = DemoStore(),
            recordAudit = { _, _, _ -> },
            recordFailure = BrokerLog::recordFailure,
            switchOffPinUnlock = {},
            onChanged = {},
            dispatcher = Dispatchers.Unconfined,
        )
        runBlocking {
            modules.rescan()
            declarations.keys.forEach { packageName ->
                check(modules.approve(requireNotNull(modules.findApproval(packageName)))) { "The demo module $packageName was not approved" }
            }
        }
        return modules
    }

    private class DemoPackages : ModulePackages {
        override fun listModuleServices() = declarations.keys.map { DiscoveredService(it, isExported = true, ModuleProtocol.BIND_PERMISSION, RESOURCE_ID) }

        override fun readDeclarationBytes(service: DiscoveredService, resourceId: Int) = declarations.getValue(service.packageName).toByteArray()

        override fun findPackage(packageName: String) = declarations[packageName]?.let {
            DiscoveredPackage(packageName, "Example module", setOf(signer), emptyList(), hasInternet = false, installedAtMs = 1, updatedAtMs = 1)
        }

        override fun hasSigningCertificate(packageName: String, sha256Digest: ByteArray) = sha256Digest.toHex() == signer
    }

    private class DemoStore : ModuleStore {
        private val records = mutableMapOf<String, ApprovedModule>()
        private val providers = mutableMapOf<ModuleInterface, String>()

        override fun find(packageName: String) = records[packageName]
        override fun hasRecord(packageName: String) = packageName in records
        override fun listAll() = records.values.toList()
        override fun save(record: ApprovedModule) { records[record.packageName] = record }
        override fun listProviders() = providers.toMap()
        override fun saveProvider(key: ModuleInterface, packageName: String) { providers[key] = packageName }
        override fun deleteProvider(key: ModuleInterface) { providers.remove(key) }
        override fun <T> transaction(write: () -> T): T = write()
    }
}
