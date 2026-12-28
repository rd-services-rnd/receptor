package receptor.conventions

import kotlin.test.Test
import kotlin.test.assertEquals

class PackageLayoutTest {
    private fun files(folder: String, count: Int) = (1..count).map { SourceFile("$folder/F$it.kt", "") }

    @Test fun `a package past the cap is crowded and one at the cap is not`() {
        val atCap = files("a/full", PackageLayout.MAX_FILES_PER_PACKAGE)
        val pastCap = files("a/over", PackageLayout.MAX_FILES_PER_PACKAGE + 1)
        assertEquals(listOf(PackageLayout.Crowded("a/over", PackageLayout.MAX_FILES_PER_PACKAGE + 1)), PackageLayout.listCrowded(atCap + pastCap))
    }

    @Test fun `manifest classes in the app's own package are read from relative and full names, and others are not`() {
        val manifest = """
            <uses-permission android:name="android.permission.CAMERA" />
            <application android:name=".ExampleApp" android:label="x">
            <activity android:name=".MainActivity" />
            <activity-alias android:name="Alias" android:targetActivity=".MainActivity" />
            <service
                android:name="app.example.SyncService"
                android:exported="false" />
            <receiver android:name="app.example.inner.InnerReceiver" />
            <provider android:name="androidx.startup.InitializationProvider" />
        """
        assertEquals(PackageLayout.EntryPoints("ExampleApp", setOf("ExampleApp", "MainActivity", "SyncService")), PackageLayout.parseEntryPoints(manifest, "app.example"))
    }

    @Test fun `the root may hold manifest classes and the application's log, and nothing else`() {
        val allowed = PackageLayout.EntryPoints("ExampleApp", setOf("ExampleApp", "MainActivity")).allowedRootNames
        assertEquals(setOf("ExampleApp", "MainActivity", "ExampleLog"), allowed)
        val root = listOf("ExampleApp", "MainActivity", "ExampleLog", "Helpers").map { SourceFile("app/example/$it.kt", "") }
        assertEquals(listOf("app/example/Helpers.kt"), PackageLayout.listStrayAndroidRootFiles(root, allowed))
    }

    @Test fun `the namespace comes from the build script`() {
        assertEquals("app.example", PackageLayout.parseNamespace("android {\n    namespace = \"app.example\"\n}"))
    }

    @Test fun `the relay root may hold the Worker's main file and the file that declares its Env, and nothing else`() {
        val main = PackageLayout.parseWranglerMain("name = \"relay\"\nmain = \"src/index.ts\"\n")
        val root = listOf(
            SourceFile("services/relay/src/index.ts", "export default {}"),
            SourceFile("services/relay/src/env.ts", "export interface Env extends A {}"),
            SourceFile("services/relay/src/helpers.ts", "export const x = 1"),
        )
        assertEquals(listOf("services/relay/src/helpers.ts"), PackageLayout.listStrayRelayRootFiles(root, main))
    }
}
