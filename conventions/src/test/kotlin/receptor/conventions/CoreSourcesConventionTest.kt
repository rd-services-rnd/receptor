package receptor.conventions

import kotlin.test.Test
import kotlin.test.assertEquals

class CoreSourcesConventionTest {
    @Test fun coreReceivesTimeAndEntropyFromCallers() {
        val files = tree.kotlinFiles("core").filter { "/src/main/" in it.path }
        requireFound("core production files", files.size, 100)
        val systemSource = Regex("""\b(?:System\.(?:currentTimeMillis|nanoTime)|(?:Instant|LocalDate|LocalDateTime|OffsetDateTime|ZonedDateTime)\.now|Clock\.System|SecureRandom|(?:kotlin\.random|java\.util)\.Random|UUID\.randomUUID|Math\.random)\b""")
        val found = files.flatMap { file ->
            systemSource.findAll(KotlinComments.codeOnly(file.text)).map { file.path to it.value }.toList()
        }
        assertEquals(emptyList(), found)
    }
}
