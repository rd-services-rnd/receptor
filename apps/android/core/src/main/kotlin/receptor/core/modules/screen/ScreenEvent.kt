package receptor.core.modules.screen

import receptor.core.modules.ModuleEvent

object ScreenEvent {
    val FRONT_CHANGED = ModuleEvent(1, ScreenReply.FrontApp.serializer())
    val ACTING_STOPPED = ModuleEvent(3, ScreenReply.Empty.serializer())
}
