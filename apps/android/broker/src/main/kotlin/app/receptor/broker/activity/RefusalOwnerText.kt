package app.receptor.broker.activity

import app.receptor.broker.R
import receptor.core.approval.AskLimit
import receptor.core.cli.BusyCause
import receptor.core.cli.NotFoundText
import receptor.core.cli.PausedText
import receptor.core.cli.Reason
import receptor.core.cli.UnavailableCause

internal fun toRefusalOwnerText(refusal: ActivityFeed.Refusal, msg: String?, getText: (Int, List<Any>) -> String): String = when (refusal) {
    ActivityFeed.Refusal.Unknown -> getText(R.string.feed_receptor_stopped_it, emptyList())
    is ActivityFeed.Refusal.Known -> toKnownRefusalOwnerText(refusal.reason, msg, getText)
}

private fun toKnownRefusalOwnerText(reason: Reason, msg: String?, getText: (Int, List<Any>) -> String): String =
    when (reason) {
        Reason.DECLINED -> getText(R.string.feed_you_said_no, emptyList())
        Reason.NO_ANSWER -> getText(R.string.feed_no_answer, emptyList())
        Reason.PAUSED -> PausedText.findPausedAgent(msg)?.let { getText(R.string.feed_agent_was_paused, listOf(it)) }
            ?: getText(R.string.feed_receptor_was_paused, emptyList())
        Reason.ASKING_PAUSED -> getText(R.string.feed_asking_stopped, listOf(AskLimit.WINDOW_MS / 60_000, AskLimit.MISSES_BEFORE_PAUSE))
        Reason.READ_ONLY -> getText(R.string.feed_connection_read_only, emptyList())
        Reason.APP_NOT_ALLOWED -> getText(R.string.feed_app_not_allowed, emptyList())
        Reason.NOT_IN_PEOPLE -> getText(R.string.feed_not_in_people, emptyList())
        Reason.HIDDEN -> msg?.substringBefore(";")?.removeSuffix(".")?.takeIf { it.isNotBlank() } ?: getText(R.string.feed_hidden_from_agents, emptyList())
        Reason.NEVER -> msg?.substringBefore(". Agents can never")?.removeSuffix(".")?.takeIf { !it.contains("whatever") }
            ?.let { getText(R.string.feed_never_allowed_because, listOf(it.replaceFirstChar { c -> c.uppercase() })) } ?: getText(R.string.feed_never_allowed, emptyList())
        Reason.NOT_FOUND -> NotFoundText.findOwnerSentence(msg) ?: getText(R.string.feed_not_found, emptyList())
        Reason.AMBIGUOUS -> msg?.let(::toAmbiguousWords) ?: getText(R.string.feed_more_than_one_matched, emptyList())
        Reason.BUSY -> getText(toBusyLine(BusyCause.fromMessage(msg)), emptyList())
        Reason.ABILITY_OFF -> getText(R.string.feed_access_off, emptyList())
        Reason.UNAVAILABLE -> getText(toUnavailableLine(UnavailableCause.find(msg)), emptyList())
        Reason.FAILED -> getText(R.string.feed_it_failed, emptyList())
        Reason.LOCKED -> getText(R.string.feed_phone_was_locked, emptyList())
        Reason.NO_PIN -> getText(R.string.feed_no_saved_pin, emptyList())
        Reason.NOT_PASSWORD_FIELD -> getText(R.string.feed_no_pin_field, emptyList())
        Reason.NO_SHELL -> getText(R.string.feed_agent_cant_run_code, emptyList())
        Reason.NO_SANDBOX -> getText(R.string.feed_sandbox_not_installed, emptyList())
        Reason.SANDBOX_FULL -> getText(R.string.feed_sandbox_full_or_silent, emptyList())
    }

private fun toBusyLine(cause: BusyCause): Int = when (cause) {
    BusyCause.NOTIFICATION_LIMIT -> R.string.agent_messages_limit
    BusyCause.WAIT_EXPIRED -> R.string.feed_waited_too_long
    BusyCause.IMMEDIATE -> R.string.feed_phone_busy
}

private fun toUnavailableLine(cause: UnavailableCause?): Int = when (cause) {
    UnavailableCause.FRONT_APP_UNKNOWN -> R.string.feed_front_app_unknown
    UnavailableCause.NO_LINK_ADDRESS -> R.string.feed_no_link_address
    null -> R.string.feed_receptor_couldnt
}

private fun toAmbiguousWords(msg: String): String? {
    val m = Regex("""^(\d+) things in (.+?) match \((.+?)\):""").find(msg) ?: return msg.substringBefore(": ").removeSuffix(".").takeIf { it.isNotEmpty() }
    val (n, where, what) = m.destructured
    val count = listOf("No", "One", "Two", "Three", "Four", "Five", "Six", "Seven", "Eight", "Nine").getOrNull(n.toInt()) ?: n
    val verb = what.replaceFirst("says ", "say ").replaceFirst("contains ", "contain ").replaceFirst("is labelled ", "are labelled ").replaceFirst("has id ", "have id ")
    return "$count things in $where $verb"
}
