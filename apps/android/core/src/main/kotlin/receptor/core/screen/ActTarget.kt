package receptor.core.screen

import receptor.core.Exit
import receptor.core.cli.CommandFailure

object ActTarget {
    fun requireKnownPackage(pkg: String?): String =
        pkg ?: throw CommandFailure(Exit.RETRY_LATER, "couldn't tell which app is under that point yet; nothing was done")
}
