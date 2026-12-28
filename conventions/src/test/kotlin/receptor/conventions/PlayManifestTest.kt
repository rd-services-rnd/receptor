package receptor.conventions

import org.w3c.dom.Element
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertEquals

class PlayManifestTest {
    private fun listPermissions(module: ModuleFolder): Set<String> {
        val file = tree.getModuleFolder(module.moduleName).resolve("src/main/AndroidManifest.xml")
        val nodes = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = false }.newDocumentBuilder().parse(file).documentElement.getElementsByTagName("uses-permission")
        return (0 until nodes.length).map { (nodes.item(it) as Element).getAttribute("android:name") }.toSet()
    }

    @Test fun receptorAsksForTheExactAlarmsTheOwnerAllowsNotTheOnesPlayKeepsForAlarmApps() {
        val alarms = listPermissions(ModuleFolder.BROKER).filter { it.endsWith("_EXACT_ALARM") }.toSet()
        assertEquals(setOf("android.permission.SCHEDULE_EXACT_ALARM"), alarms)
    }

    @Test fun receptorDeclaresNoTextMessagePermissions() {
        val textMessages = setOf("android.permission.READ_SMS", "android.permission.RECEIVE_SMS", "android.permission.SEND_SMS")
        assertEquals(emptySet(), listPermissions(ModuleFolder.BROKER) intersect textMessages)
    }

    @Test fun receptorDeclaresNoAccessibilityService() {
        val file = tree.getModuleFolder(ModuleFolder.BROKER.moduleName).resolve("src/main/AndroidManifest.xml")
        assertEquals(false, "android.accessibilityservice.AccessibilityService" in file.readText())
    }
}
