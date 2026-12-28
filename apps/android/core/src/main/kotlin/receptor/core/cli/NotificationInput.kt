package receptor.core.cli

object NotificationInput {
    class Description(val id: String, val duration: String?)
    class Listing(val since: Result<SinceInput>, val packageName: String?, val description: Description)
    class Item(val id: Result<String>, val description: Description)
    class Snooze(val item: Item, val durationMs: Result<Long>)
    class Dismiss(val target: Target, val hasOnePositional: Boolean, val description: Description)

    sealed interface Target {
        data object All : Target
        class App(val packageName: String) : Target
        class Ids(val values: Result<List<String>>) : Target
    }

    fun parseList(args: Args, recordInputFailure: (String) -> Unit) = Listing(
        SinceInput.parse(args, recordInputFailure), args.opt("app"), parseDescription(args),
    )

    fun parseItem(args: Args, recordInputFailure: (String) -> Unit) = Item(
        parseArgument(recordInputFailure) { args.positional(0, "notification id (from 'receptor notif list')") }, parseDescription(args),
    )

    fun parseSnooze(args: Args, recordInputFailure: (String) -> Unit) = Snooze(
        parseItem(args, recordInputFailure),
        parseArgument(recordInputFailure) { Times.duration(args.positional(1, "duration, e.g. 30m")) },
    )

    fun parseDismiss(args: Args, recordInputFailure: (String) -> Unit): Dismiss {
        val pkg = args.opt("app")
        val target = when {
            args.flag("all") -> Target.All
            pkg != null -> Target.App(pkg)
            else -> Target.Ids(parseArgument(recordInputFailure) {
                args.positionals.ifEmpty { throw UsageException("give notification ids, --app PACKAGE or --all") }
            })
        }
        return Dismiss(target, args.positionals.size == 1, parseDescription(args))
    }

    private fun parseDescription(args: Args) = Description(args.positionals.firstOrNull().orEmpty(), args.positionals.getOrNull(1))
}
