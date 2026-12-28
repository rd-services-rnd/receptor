package receptor.core.cli

import receptor.core.Exit
import receptor.core.gateway.DeviceSet
import receptor.core.files.FileSize

sealed interface FileLinkInput {
    class Share(val path: Result<CommandPath>, val ttlMs: Result<Long>, val isOnce: Boolean, val device: Result<DeviceSet.Handle?>, val description: Description) : FileLinkInput
    class Receive(val directory: Result<CommandPath>, val ttlMs: Result<Long>, val maxBytes: Result<Long>, val description: Description) : FileLinkInput
    class Revoke(val target: Result<RevokeTarget>) : FileLinkInput

    sealed interface RevokeTarget {
        data object All : RevokeTarget
        class Id(val prefix: String) : RevokeTarget
    }

    companion object {
        const val MAX_TTL_MS = 7L * 24 * 3600_000
        const val DEFAULT_DIRECTORY = "~/inbox"
        private const val DEFAULT_TTL_MS = 3_600_000L
        private const val DEFAULT_MAX_MB = 500
        private const val MAX_MB = 4000
        private const val MIN_ID_LENGTH = 6

        fun parseShare(args: Args, context: ArgumentContext, recordInputFailure: (String) -> Unit): Share {
            val device = parseArgument(recordInputFailure) {
                args.opt("device")?.let { value ->
                    if (args.all("device").size != 1) throw UsageException("Choose one device.")
                    DeviceSet.Handle.find(value) ?: throw UsageException("Choose a device from receptor devices.")
                }
            }
            val target = device.getOrNull()?.value
            val path = parseArgument(recordInputFailure) { CommandPath.parse(args.positional(0, "path"), context) }
            val shownPath = path.map { it.toOwnerText(context.home) }.getOrDefault(args.positionals.firstOrNull().orEmpty())
            val name = shownPath.substringAfterLast('/')
            val fields = listOfNotNull("File" to shownPath, target?.let { "To" to it }, args.opt("ttl")?.let { "Link lasts" to it })
            return Share(
                path,
                parseArgument(recordInputFailure) { parseTtl(args) },
                args.flag("once"),
                device,
                Description("Share a file", fields, done = if (target == null) "Shared a link to $name" else "Shared $name with $target"),
            )
        }

        fun parseReceive(args: Args, context: ArgumentContext, recordInputFailure: (String) -> Unit): Receive {
            val typedDirectory = args.opt("to") ?: DEFAULT_DIRECTORY
            val directory = parseArgument(recordInputFailure) { CommandPath.parse(typedDirectory, context) }
            val shownDirectory = directory.map { it.toOwnerText(context.home) }.getOrDefault(typedDirectory)
            return Receive(
                directory,
                parseArgument(recordInputFailure) { parseTtl(args) },
                parseArgument(recordInputFailure) { (args.int("max-mb") ?: DEFAULT_MAX_MB).coerceIn(1, MAX_MB) * FileSize.BYTES_PER_MB },
                Description("Make an upload link", listOf("Into" to shownDirectory), done = "Made an upload link into $shownDirectory"),
            )
        }

        fun parseRevoke(args: Args, recordInputFailure: (String) -> Unit) = Revoke(parseArgument(recordInputFailure) {
            val id = args.positional(0, "link id (from 'receptor files links') or 'all'")
            if (id == "all") RevokeTarget.All else {
                if (id.length < MIN_ID_LENGTH) throw CommandFailure(Exit.USAGE, "give at least $MIN_ID_LENGTH characters of the id")
                RevokeTarget.Id(id)
            }
        })

        private fun parseTtl(args: Args): Long {
            val ttl = args.opt("ttl")?.let(Times::duration) ?: DEFAULT_TTL_MS
            if (ttl > MAX_TTL_MS) throw CommandFailure(Exit.USAGE, "--ttl can be at most 7d")
            return ttl
        }
    }
}
