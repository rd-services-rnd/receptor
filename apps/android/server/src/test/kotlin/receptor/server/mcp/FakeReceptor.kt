package receptor.server.mcp

import java.io.File

object FakeReceptor {
    fun write(dir: File): File = File(dir, "fake-receptor").apply {
        writeText(
            """
            #!/bin/sh
            if [ "${'$'}2" = --out ]; then printf 'private report\n' > "${'$'}3"; fi
            for a in "${'$'}@"; do printf '[%s]' "${'$'}a"; done
            printf '\ncwd:%s\n' "${'$'}(/bin/pwd)"
            printf 'stdin:'
            /bin/cat
            """.trimIndent() + "\n",
        )
        setExecutable(true)
    }
}
