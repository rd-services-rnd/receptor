package receptor.core.cli

import receptor.core.Exit

class AppIntentInput private constructor(
    val action: String,
    val data: String?,
    val mimeType: String?,
    val packageName: String?,
    val namedPackage: String?,
    val component: Result<Component>,
    val categories: List<String>,
    val extras: Result<List<Extra>>,
    val isChooser: Boolean,
) {
    sealed interface Component {
        data object Default : Component
        class Explicit(val packageName: String, val className: String) : Component
    }

    class Extra(val key: String, val value: String)

    companion object {
        private const val DEFAULT_ACTION = "android.intent.action.VIEW"

        fun parse(args: Args, recordInputFailure: (String) -> Unit): AppIntentInput {
            val packageName = args.opt("package")
            val component = args.opt("component")
            return AppIntentInput(
                args.opt("action") ?: DEFAULT_ACTION, args.opt("data"), args.opt("type"), packageName,
                packageName ?: component?.substringBefore('/'),
                parseArgument(recordInputFailure) {
                    component?.let { text ->
                        val (pkg, cls) = text.split('/', limit = 2).takeIf { it.size == 2 }
                            ?: throw CommandFailure(Exit.USAGE, "--component is pkg/class")
                        if (packageName != null && packageName != pkg) throw CommandFailure(Exit.USAGE, "--package and --component name different apps")
                        Component.Explicit(pkg, if (cls.startsWith(".")) pkg + cls else cls)
                    } ?: Component.Default
                }, args.all("category"),
                parseArgument(recordInputFailure) {
                    args.all("extra").map { text ->
                        val (key, value) = text.split('=', limit = 2).takeIf { it.size == 2 }
                            ?: throw CommandFailure(Exit.USAGE, "--extra is key=value")
                        Extra(key, value)
                    }
                }, args.flag("chooser"),
            )
        }
    }
}
