package receptor.core.cli

import receptor.core.Exit

sealed interface OutboundInput {
    class Sms(val recipient: Recipient, val message: Message) : OutboundInput
    class Dial(val recipient: Recipient) : OutboundInput
    class Reply(val recipient: Recipient, val message: Message) : OutboundInput

    class Recipient private constructor(val description: String, val value: Result<String>) {
        companion object {
            fun parse(args: Args, label: String, recordInputFailure: (String) -> Unit) = Recipient(
                args.positionals.firstOrNull().orEmpty(),
                parseArgument(recordInputFailure) { args.positional(0, label) },
            )
        }
    }

    class Message private constructor(val description: String, val value: Result<String>) {
        fun requireForCheck(): String = value.getOrElse { throw UsageException(it.message.orEmpty()) }

        companion object {
            fun parse(args: Args, missing: String, recordInputFailure: (String) -> Unit): Message {
                val text = args.positionals.drop(1).joinToString(" ")
                return Message(text, parseArgument(recordInputFailure) { text.ifBlank { throw CommandFailure(Exit.USAGE, missing) } })
            }
        }
    }

    companion object {
        fun parseSms(args: Args, recordInputFailure: (String) -> Unit) = Sms(
            Recipient.parse(args, "recipient (name or number)", recordInputFailure),
            Message.parse(args, "missing message text", recordInputFailure),
        )

        fun parseDial(args: Args, recordInputFailure: (String) -> Unit) = Dial(
            Recipient.parse(args, "who to call", recordInputFailure),
        )

        fun parseReply(args: Args, recordInputFailure: (String) -> Unit) = Reply(
            Recipient.parse(args, "notification id", recordInputFailure),
            Message.parse(args, "missing reply text", recordInputFailure),
        )
    }
}
