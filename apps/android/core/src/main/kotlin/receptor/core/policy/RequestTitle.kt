package receptor.core.policy

import receptor.core.cli.Description
import receptor.core.toAndList

sealed interface RequestTitle {
    data class Confirmation(val request: ConfirmRequest) : RequestTitle
    data class AppAllowance(val app: String) : RequestTitle

    enum class Format {
        ACTION, RUN_COMMAND, LOOK_AT_FILE, TAP_ELEMENT, TAP_IN_APP, TYPE_IN_APP, APP_ALLOWANCE,
    }

    fun toText(format: (Format, List<String>) -> String): String = when (this) {
        is AppAllowance -> format(Format.APP_ALLOWANCE, listOf(app))
        is Confirmation -> {
            val who = request.clientName
            val act = request.messagingAct
            val path = request.viewPath
            val description = request.description
            when {
                request.steps.isNotEmpty() -> format(Format.ACTION, listOf(who, buildBatchAction(request.steps)))
                act is MessagingAct.Tap -> {
                    val element = act.element
                    if (element == null) format(Format.TAP_IN_APP, listOf(who, act.app))
                    else format(Format.TAP_ELEMENT, listOf(who, element, act.app))
                }
                act is MessagingAct.Type -> format(Format.TYPE_IN_APP, listOf(who, act.app))
                path != null -> format(Format.LOOK_AT_FILE, listOf(who, path.trimEnd('/').substringAfterLast('/').ifEmpty { path }))
                description != null -> format(Format.ACTION, listOf(who, description.title.replaceFirstChar { it.lowercase() }))
                else -> format(Format.RUN_COMMAND, listOf(who, request.action))
            }
        }
    }

    private fun buildBatchAction(steps: List<RequestStep>): String {
        fun noun(d: Description?) = if (d?.change != null) "change" to "changes" else when (d?.title) {
            "Send a text" -> "text" to "texts"
            "Make a call" -> "call" to "calls"
            "Answer a notification" -> "answer" to "answers"
            "Share a file" -> "shared file" to "shared files"
            else -> "command" to "commands"
        }
        fun names(list: List<RequestStep>): String {
            val who = list.mapNotNull { it.description?.fields?.firstOrNull { f -> f.first == "To" }?.second?.substringBefore(" +") }.distinct()
            return when {
                who.isEmpty() -> ""
                who.size == 1 -> "to ${who[0]}"
                who.size <= 3 -> "to " + who.toAndList()
                else -> "to " + who.take(3).joinToString(", ") + " and ${who.size - 3} more"
            }
        }
        val groups = steps.groupBy { noun(it.description) }
        if (groups.size == 1) {
            val (n, list) = groups.entries.single()
            val verb = when (n.first) {
                "text", "answer" -> "send"
                "call", "change" -> "make"
                "shared file" -> "share"
                else -> "run"
            }
            val count = if (list.size == 1) "a ${n.first}" else "${list.size} ${n.second}"
            val who = names(list)
            return "$verb $count" + if (who.isNotEmpty()) ": $who" else ""
        }
        val parts = groups.map { (n, list) ->
            val who = names(list)
            (if (list.size == 1) "a ${n.first}" else "${list.size} ${n.second}") + if (who.isNotEmpty()) " ($who)" else ""
        }
        return "do ${steps.size} things: " + parts.toAndList()
    }
}
