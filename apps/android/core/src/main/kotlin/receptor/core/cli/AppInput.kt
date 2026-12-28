package receptor.core.cli

object AppInput {
    class Package(val name: Result<String>)
    class Open(val uri: Result<String>, val packageName: String?)

    fun parseLaunch(args: Args, recordInputFailure: (String) -> Unit) = Package(
        parseArgument(recordInputFailure) { args.positional(0, "package (see 'receptor app list')") },
    )

    fun parseStop(args: Args, recordInputFailure: (String) -> Unit) = Package(
        parseArgument(recordInputFailure) { args.positional(0, "package") },
    )

    fun parseOpen(args: Args, recordInputFailure: (String) -> Unit) = Open(
        parseArgument(recordInputFailure) {
            val uri = args.positional(0, "URI")
            if (args.opt("package") == null && '.' in uri && receptor.core.modules.ModulePackageName.isValid(uri)) {
                throw UsageException("app open needs a link. To open an app, use `receptor app launch $uri`.")
            }
            uri
        }, args.opt("package"),
    )
}
