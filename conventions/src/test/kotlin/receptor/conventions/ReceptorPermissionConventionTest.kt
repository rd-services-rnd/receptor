package receptor.conventions

import org.w3c.dom.Element
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertEquals

class ReceptorPermissionConventionTest {
    private class Manifest(val name: String, val root: Element)

    private val manifests = listOf(
        ModuleFolder.BROKER to "main",
        ModuleFolder.RUNTIME to "main",
        ModuleFolder.SANDBOX to "main",
        ModuleFolder.SANDBOX to "offline",
        ModuleFolder.SHELLKIT to "main",
        ModuleFolder.ANDROIDKIT to "main",
    ).map { (module, sourceSet) -> readManifest(module, sourceSet) }

    private fun readManifest(module: ModuleFolder, sourceSet: String): Manifest {
        val file = tree.getModuleFolder(module.moduleName).resolve("src/$sourceSet/AndroidManifest.xml")
        val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).documentElement
        return Manifest("${module.moduleName}/$sourceSet", root)
    }

    private fun Element.listElements(tag: String): List<Element> {
        val nodes = getElementsByTagName(tag)
        return (0 until nodes.length).map { nodes.item(it) as Element }
    }

    private fun Element.androidName(): String = getAttribute("android:name")

    private fun isReceptorPermission(name: String) = name.startsWith(RECEPTOR_PERMISSION_PREFIX)

    @Test fun eachAppRequestsOnlyTheReceptorPermissionsItNeeds() {
        val requested = manifests.associate { manifest ->
            manifest.name to manifest.root.listElements("uses-permission").map { it.androidName() }.filter(::isReceptorPermission).toSet()
        }
        assertEquals(
            mapOf(
                "broker/main" to setOf(CONTROL, BIND_MODULE),
                "runtime/main" to emptySet(),
                "sandbox/main" to emptySet(),
                "sandbox/offline" to emptySet(),
                "shellkit/main" to emptySet(),
                "androidkit/main" to emptySet(),
            ),
            requested,
        )
    }

    @Test fun theCameraPreviewIsPrivateInEveryBuild() {
        val broker = manifests.single { it.name == "broker/main" }
        val preview = broker.root.listElements("activity").single { it.androidName() == ".CaptureActivity" }
        assertEquals("false", preview.getAttribute("android:exported"))
    }

    @Test fun moduleServicesTakeBindModuleAndEveryOtherReceptorComponentTakesControl() {
        val guarded = manifests.flatMap { manifest ->
            COMPONENT_TAGS.flatMap { manifest.root.listElements(it) }
                .filter { isReceptorPermission(it.getAttribute("android:permission")) }
                .map { "${manifest.name} ${it.androidName()}" to it.getAttribute("android:permission") }
        }.toMap()
        assertEquals(
            mapOf(
                "broker/main .CaptureActivity" to CONTROL,
                "runtime/main .PermissionActivity" to CONTROL,
                "runtime/main .CodeSettingsActivity" to CONTROL,
                "runtime/main .CodeModuleService" to BIND_MODULE,
                "sandbox/main .SandboxModuleService" to BIND_MODULE,
            ),
            guarded,
        )
    }

    @Test fun anAppThatNamesAReceptorPermissionDefinesItAsASignaturePermission() {
        val undefined = manifests.flatMap { manifest ->
            val named = manifest.root.listElements("uses-permission").map { it.androidName() } +
                COMPONENT_TAGS.flatMap { manifest.root.listElements(it) }.map { it.getAttribute("android:permission") }
            val defined = manifest.root.listElements("permission")
                .filter { it.getAttribute("android:protectionLevel") == SIGNATURE }
                .map { it.androidName() }
                .toSet()
            named.filter(::isReceptorPermission).distinct().filterNot(defined::contains).map { "${manifest.name}: $it" }
        }
        assertEquals(emptyList(), undefined)
    }

    @Test fun noAppRequestsPackageInstallOrDeletePermissions() {
        val declared = manifests.associate { manifest ->
            manifest.name to manifest.root.listElements("uses-permission")
                .map { it.androidName() }
                .filter { it in PACKAGE_INSTALL_PERMISSIONS }
                .toSet()
        }
        assertEquals(
            mapOf(
                "broker/main" to emptySet(),
                "runtime/main" to emptySet(),
                "sandbox/main" to emptySet(),
                "sandbox/offline" to emptySet(),
                "shellkit/main" to emptySet(),
                "androidkit/main" to emptySet(),
            ),
            declared,
        )
    }

    private companion object {
        const val RECEPTOR_PERMISSION_PREFIX = "app.receptor.permission."
        const val CONTROL = "app.receptor.permission.CONTROL"
        const val BIND_MODULE = "app.receptor.permission.BIND_MODULE"
        const val SIGNATURE = "signature"
        val PACKAGE_INSTALL_PERMISSIONS = setOf(
            "android.permission.REQUEST_INSTALL_PACKAGES",
            "android.permission.REQUEST_DELETE_PACKAGES",
            "android.permission.UPDATE_PACKAGES_WITHOUT_USER_ACTION",
        )
        val COMPONENT_TAGS = listOf("activity", "service", "receiver", "provider")
    }
}
