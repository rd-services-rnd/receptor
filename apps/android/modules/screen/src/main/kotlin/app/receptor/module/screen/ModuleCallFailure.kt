package app.receptor.module.screen

import receptor.core.modules.screen.ScreenRefusal

internal class ModuleCallFailure(val reason: ScreenRefusal) : Exception()
