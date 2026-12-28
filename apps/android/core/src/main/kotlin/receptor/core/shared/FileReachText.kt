package receptor.core.shared

import receptor.core.cli.CommandFailure
import receptor.core.cli.Reason
import receptor.core.cli.Reasons

object FileReachText {
    private const val ASK_HINT = "To ask for a folder or file, run receptor files request \"<what you need>\"."
    private const val RETRY_HINT = "Run it again in a minute."

    fun buildOutOfReach(path: String): CommandFailure =
        Reasons.fail(Reason.NOT_FOUND, "Receptor can't reach $path.", "It reaches your own files and ${SharedItem.ROOT}/. $ASK_HINT")

    fun buildOwnInShell(path: String): CommandFailure =
        Reasons.fail(Reason.FAILED, "${path.ifEmpty { "~" }} is in your own folder.", "Use exec with ls and cat for your own files.")

    fun buildFolder(path: String): CommandFailure = Reasons.fail(Reason.FAILED, "$path is a folder.", "Use receptor files list $path.")

    fun buildMissing(path: String): CommandFailure = Reasons.fail(Reason.NOT_FOUND, "Receptor can't find $path on the phone.", ASK_HINT)

    fun buildSlow(path: String): CommandFailure = Reasons.fail(Reason.UNAVAILABLE, "$path didn't open in time.", RETRY_HINT)

    fun buildDeclined(owner: String): CommandFailure =
        Reasons.fail(Reason.DECLINED, "$owner didn't share anything.", "Don't ask again for an hour.")

    fun buildBusy(): CommandFailure =
        Reasons.fail(Reason.BUSY, "Your last request is still waiting on the phone.", "Wait for an answer to it first.")

    fun buildTooBig(path: String, sizeBytes: Long): CommandFailure =
        Reasons.fail(Reason.FAILED, "$path is ${sizeBytes / 1024} KB, too big to print.", "Use view with lines, or --out.")

    fun buildNotText(path: String, sizeBytes: Long): CommandFailure =
        Reasons.fail(Reason.FAILED, "$path isn't text ($sizeBytes bytes).", "Use view for images.")
}
