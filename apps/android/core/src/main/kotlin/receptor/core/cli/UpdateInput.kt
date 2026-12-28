package receptor.core.cli

object UpdateInput {
    fun parse(args: Args, recordInputFailure: (String) -> Unit): Result<UpdateInput> = parseArgument(recordInputFailure) {
        args.opt("file") ?: throw UsageException("--file is required")
        if (!args.flag("from-stdin")) throw UsageException("run it through the receptor command: --file PATH")
        UpdateInput
    }
}
