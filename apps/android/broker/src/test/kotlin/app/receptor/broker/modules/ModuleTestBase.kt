package app.receptor.broker.modules

import kotlinx.coroutines.Dispatchers
import receptor.core.audit.AuditAction
import receptor.core.modules.ApprovedModule
import receptor.core.modules.ModuleInterface
import receptor.core.modules.ModuleProtocol
import receptor.core.sha256Hex
import receptor.core.toHex
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

internal abstract class ModuleTestBase {
    val packages = FakeModulePackages()
    val records = FakeModuleStore()
    val audit = mutableListOf<Triple<String, AuditAction, String>>()
    val failures = mutableListOf<String>()
    var changes = 0
    var pinSwitchOffs = 0
    val modules = InstalledModules(
        packages, records, { actor, action, detail -> audit += Triple(actor, action, detail) },
        { failures += it }, { pinSwitchOffs++ }, { changes++ }, Dispatchers.Unconfined,
    )

    protected suspend fun approve(packageName: String) {
        modules.rescan()
        assertTrue(modules.approve(assertNotNull(modules.findApproval(packageName))))
    }

    class FakeModuleStore : ModuleStore {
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

    class FakeModulePackages : ModulePackages {
        val services = mutableListOf<DiscoveredService>()
        val info = mutableMapOf<String, DiscoveredPackage>()
        val contents = mutableMapOf<Pair<String, Int>, ByteArray>()
        private val lineages = mutableMapOf<String, Set<String>>()
        val resourcesRead = mutableListOf<Pair<String, Int>>()
        val signerChecks = mutableListOf<Pair<String, String>>()
        var queryFailed = false
        var certificateLookupFailed = false

        fun add(
            packageName: String,
            text: String,
            permission: String = ModuleProtocol.BIND_PERMISSION,
            isExported: Boolean = true,
            resourceId: Int? = RESOURCE_ID,
            hasInternet: Boolean = false,
            className: String = "",
        ) {
            services += DiscoveredService(packageName, isExported, permission, resourceId, className)
            info[packageName] = DiscoveredPackage(packageName, packageName, setOf(SIGNER), emptyList(), hasInternet, 1, 1)
            if (resourceId != null) contents[packageName to resourceId] = text.toByteArray()
        }

        fun changeSigners(packageName: String, signers: Set<String>, lineage: Set<String> = signers) {
            val previous = info.getValue(packageName)
            info[packageName] = previous.copy(signerDigests = signers, updatedAtMs = previous.updatedAtMs + 1)
            lineages[packageName] = lineage
        }

        override fun listModuleServices() = services.toList().takeUnless { queryFailed }
        override fun findPackage(packageName: String) = info[packageName]

        override fun readDeclarationBytes(service: DiscoveredService, resourceId: Int): ByteArray? {
            val key = service.packageName to resourceId
            resourcesRead += key
            return contents[key]
        }

        override fun hasSigningCertificate(packageName: String, sha256Digest: ByteArray): Boolean? {
            if (certificateLookupFailed) return null
            val digest = sha256Digest.toHex()
            signerChecks += packageName to digest
            return digest in (lineages[packageName] ?: info.getValue(packageName).signerDigests)
        }
    }


    companion object {
        const val SCREEN = "test.module.screen"
        const val TEXTS = "test.module.texts"
        const val PIN = "test.module.pin"
        const val RESOURCE_ID = 1
        val SIGNER = sha256Hex("signer")
        val REPLACEMENT = sha256Hex("replacement")

        fun screenDeclaration(extraInterfaces: String = "") =
            """{"version":1,"id":"test.module","interfaces":["screen/1"$extraInterfaces],"abilities":[
                {"id":"screen","title":"Read screen","description":"Read the current app.","interface":"screen/1","tier":"read"}
            ]}""".trimIndent()

        fun declaration(key: String, extraFields: String = "") =
            """{"version":1,"id":"test.module","interfaces":["$key"],"abilities":[]$extraFields}"""
    }
}
