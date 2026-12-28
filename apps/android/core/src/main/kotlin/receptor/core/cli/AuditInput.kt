package receptor.core.cli

import receptor.core.Exit

object AuditInput {
    fun parse(args: Args, recordInputFailure: (String) -> Unit): Result<Unit> = parseArgument(recordInputFailure) {
        if (args.opt("since") != null) throw CommandFailure(Exit.USAGE, "--since isn't supported here yet; use --limit")
    }
}
