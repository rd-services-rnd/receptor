package receptor.conventions

import org.w3c.dom.Element
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertEquals

class AddOnManifestConventionTest {
    @Test fun anAddOnWithSharedPagesKeepsOutWhatTheirLibrariesWouldDeclare() {
        val addOns = ModuleFolder.entries.filter { it.moduleName.startsWith("modules:") && it.androidProjectPath != null }
            .filter { UIKIT_EDGE in tree.getModuleFolder(it.moduleName).resolve("build.gradle.kts").readText() }
        requireFound("add-ons that use uikit", addOns.size, 2)
        assertEquals(addOns.associate { it.moduleName to KEPT_OUT }, addOns.associate { it.moduleName to listRemoved(it) })
    }

    private fun listRemoved(module: ModuleFolder): Set<String> {
        val file = tree.getModuleFolder(module.moduleName).resolve("src/main/AndroidManifest.xml")
        val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).getElementsByTagName("*")
        return (0 until nodes.length).map { nodes.item(it) as Element }
            .filter { it.getAttribute("tools:node") == "remove" }
            .map { "${it.tagName} ${it.getAttribute("android:name")}" }
            .toSet()
    }

    private companion object {
        const val UIKIT_EDGE = "project(\":uikit\")"
        const val RECEIVER_PERMISSION = "\${applicationId}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"
        val KEPT_OUT = setOf(
            "permission $RECEIVER_PERMISSION",
            "uses-permission $RECEIVER_PERMISSION",
            "provider androidx.startup.InitializationProvider",
            "receiver androidx.profileinstaller.ProfileInstallReceiver",
        )
    }
}
