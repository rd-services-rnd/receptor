package receptor.conventions

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

class GradlePropertiesConventionTest {
    private fun listGradleProperties(file: File) =
        file.readLines().map(String::trim).filter { it.startsWith(GRADLE_PROPERTY_PREFIX) }

    @Test fun `the conventions build runs with the same Gradle properties as the app build`() {
        val appProperties = listGradleProperties(tree.toGradleRootFile(APP_PROPERTIES))
        requireFound("Gradle properties in $APP_PROPERTIES", appProperties.size, 3)
        assertEquals(appProperties, listGradleProperties(tree.root.resolve(CONVENTIONS_PROPERTIES)))
    }

    private companion object {
        const val GRADLE_PROPERTY_PREFIX = "org.gradle."
        const val APP_PROPERTIES = "gradle.properties"
        const val CONVENTIONS_PROPERTIES = "conventions/gradle.properties"
    }
}
