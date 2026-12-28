package app.receptor.broker

import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class PhotoSearchPackagingTest {
    @Test fun brokerDisablesBackupWithoutCustomExtractionRules() {
        val manifest = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/AndroidManifest.xml"))
        val application = manifest.getElementsByTagName("application").item(0) as Element
        assertEquals("false", application.getAttribute("android:allowBackup"))
        assertFalse(application.hasAttribute("android:dataExtractionRules"))
        assertFalse(File("src/main/res/xml/data_extraction_rules.xml").exists())
    }

    @Test fun photoModelsComeFromPlayServicesOnlyOnDemand() {
        val catalogue = File("../gradle/libs.versions.toml").readText()
        val notices = File("../../../THIRD_PARTY_NOTICES.md").readText()
        assertContains(catalogue, "mlkitImageLabeling = \"16.0.8\"")
        assertContains(catalogue, "mlkitTextRecognition = \"19.0.2\"")
        for ((name, version) in mapOf("image-labeling" to "mlkitImageLabeling", "text-recognition" to "mlkitTextRecognition")) {
            val module = "com.google.android.gms:play-services-mlkit-$name"
            assertContains(catalogue, "module = \"$module\", version.ref = \"$version\"")
            assertContains(notices, module)
            assertFalse("com.google.mlkit:$name" in catalogue)
            assertFalse("com.google.mlkit:$name" in notices)
        }
        val file = File("src/main/AndroidManifest.xml")
        val manifest = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val providers = manifest.getElementsByTagName("provider")
        val init = (0 until providers.length).map { providers.item(it) as Element }.single {
            it.getAttribute("android:name") == "com.google.mlkit.common.internal.MlKitInitProvider"
        }
        assertEquals("remove", init.getAttribute("tools:node"))
        assertFalse("com.google.mlkit.vision.DEPENDENCIES" in file.readText())
    }

    @Test fun noticesCreditThePhotoSubjectList() {
        val notices = File("../../../THIRD_PARTY_NOTICES.md").readText()
        assertContains(notices, "photo-subjects-mlkit.txt")
        assertContains(notices, "https://developers.google.com/ml-kit/vision/image-labeling/label-map")
        assertContains(notices, "https://creativecommons.org/licenses/by/4.0/")
    }

    @Test fun agentGuideExplainsFolderAccessAndLocalSearch() {
        val guide = File("src/main/assets/skills/receptor-basics/SKILL.md").readText()
        assertContains(guide, "Use `receptor photos search` for the photos the owner picked or shared in folders")
        assertContains(guide, "Photos that stay only in a cloud library aren't searched unless the owner picked them.")
        assertFalse("Only photos stored on the phone are searched." in guide)
        assertContains(guide, "If a subject finds nothing, try a broader one.")
        assertContains(guide, "Use `receptor photos search --sheet <path>` or `receptor photos sheet <ids>` to save up to 48 numbered thumbnails in one picture, then open only the photos you need.")
    }
}
