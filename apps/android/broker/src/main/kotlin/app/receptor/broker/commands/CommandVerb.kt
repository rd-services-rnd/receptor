package app.receptor.broker.commands

import receptor.core.cli.Description

fun verbFor(command: String, d: Description?): String {
    d?.title?.let { return it.replaceFirstChar { c -> c.lowercase() } }
    val group = command.substringBefore(' ')
    return when (group) {
        "loc" -> "read location"
        "notif" -> if (command == "notif list" || command == "notif read") "read notifications" else "use notifications"
        "screen" -> if (command in setOf("screen dump", "screen shot", "screen app")) "read the screen" else "use the screen"
        "health" -> if (command == "health read" || command == "health daily" || command == "health types") "read health data" else "change health data"
        "usage" -> "read app usage"
        "sensor" -> "read sensors"
        "content" -> "read content"
        "sms" -> "send a text"
        "call" -> if (command == "call state") "check for a call" else "make a call"
        "contacts" -> verbForItem(command, "a contact")
        "calendar" -> verbForItem(command, "an event")
        "photos" -> verbForPhotos(command)
        else -> "run a command"
    }
}

private fun verbForItem(command: String, item: String): String = when (val action = command.substringAfter(' ')) {
    "add", "edit", "delete" -> "$action $item"
    else -> "run a command"
}

private fun verbForPhotos(command: String): String = when (command) {
    "photos search" -> "search photos"
    "photos sheet" -> "make a photo contact sheet"
    "photos subjects" -> "check photo subjects"
    "photos get" -> "read a photo"
    "photos save" -> "save to Photos"
    else -> "run a command"
}
