package receptor.core.modules.screen

import receptor.core.modules.screen.ScreenReply.SetupStatus.AvoidList

enum class ScreenSetup {
    FINISHED,
    NEEDS_AVOID_LIST,
    UNKNOWN,
    ;

    companion object {
        fun from(list: AvoidList): ScreenSetup = when (list) {
            AvoidList.SAVED -> FINISHED
            AvoidList.NOT_SAVED, AvoidList.UNREADABLE -> NEEDS_AVOID_LIST
        }
    }
}
