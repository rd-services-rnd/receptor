package receptor.core.cli

object PausedText {
    private const val PAUSED_MARKER = " paused "
    private const val ON_PHONE_SUFFIX = " on the phone."
    private const val RECEPTOR_TARGET = "Receptor"

    fun buildReceptorPaused(owner: String): String = "$owner$PAUSED_MARKER$RECEPTOR_TARGET$ON_PHONE_SUFFIX"

    fun buildAgentPaused(owner: String, agent: String): String = "$owner$PAUSED_MARKER$agent$ON_PHONE_SUFFIX"

    fun findPausedAgent(message: String?): String? {
        val body = message?.removeSuffix(ON_PHONE_SUFFIX)?.takeIf { it != message } ?: return null
        val marker = body.indexOf(PAUSED_MARKER)
        if (marker <= 0) return null
        val target = body.substring(marker + PAUSED_MARKER.length).trim()
        return target.takeIf { it.isNotEmpty() && it != RECEPTOR_TARGET }
    }
}
