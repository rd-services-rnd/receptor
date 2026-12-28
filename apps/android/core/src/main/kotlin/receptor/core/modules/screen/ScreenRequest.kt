package receptor.core.modules.screen

import receptor.core.modules.hasAtMostCodePoints
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import receptor.core.modules.ModulePackageName

sealed interface ScreenRequest {
    @Serializable
    data object Empty : ScreenRequest

    @Serializable
    class Snapshot(@SerialName("package") val packageName: String, val keyboard: Boolean = false) : ScreenRequest {
        init { require(ModulePackageName.isValid(packageName)) }
    }

    @Serializable
    class PreparePin(@SerialName("package") val packageName: String, val field: NodeRef, val keys: List<NodeRef>) : ScreenRequest {
        init {
            require(ModulePackageName.isValid(packageName))
            require(keys.isEmpty() || keys.size == receptor.core.modules.pin.PinLimits.digits.count())
            require(keys.distinct().size == keys.size && keys.all { it.snapshotId == field.snapshotId && it != field })
        }
    }

    @Serializable
    class TargetApp(@SerialName("package") val packageName: String) : ScreenRequest {
        init { require(ModulePackageName.isValid(packageName)) }
    }

    @Serializable
    class Press(@SerialName("package") val packageName: String, val target: PressTarget, val kind: PressKind) : ScreenRequest {
        init {
            require(ModulePackageName.isValid(packageName))
            require(target is NodeRef || kind == PressKind.TAP || kind == PressKind.LONG)
        }
    }

    @Serializable
    class Gesture(@SerialName("package") val packageName: String, val points: List<Point>, val durationMs: Int) : ScreenRequest {
        init {
            require(ModulePackageName.isValid(packageName))
            require(points.size in 2..ScreenLimits.GESTURE_MAX_POINTS)
            require(durationMs in 1..ScreenLimits.GESTURE_MAX_DURATION_MS)
        }
    }

    @Serializable
    class Type(
        @SerialName("package") val packageName: String,
        val target: NodeRef,
        val text: String,
        val append: Boolean,
        val secret: Boolean = false,
    ) : ScreenRequest {
        init {
            require(ModulePackageName.isValid(packageName))
            require(text.hasAtMostCodePoints(ScreenLimits.TYPE_TEXT_MAX_CODE_POINTS))
        }
    }

    @Serializable
    class Key(@SerialName("package") val packageName: String, val key: ScreenKey) : ScreenRequest {
        init { require(ModulePackageName.isValid(packageName)) }
    }

    @Serializable
    class WaitFor(
        @SerialName("package") val packageName: String,
        val selector: Selector,
        val timeoutMs: Int,
        val gone: Boolean,
    ) : ScreenRequest {
        init {
            require(ModulePackageName.isValid(packageName))
            require(timeoutMs in 1..ScreenLimits.WAIT_MAX_MS)
        }
    }

    @Serializable
    class Find(@SerialName("package") val packageName: String, val selector: Selector) : ScreenRequest {
        init { require(ModulePackageName.isValid(packageName)) }
    }

    @Serializable
    class ShowActing(@SerialName("package") val packageName: String?, val active: Boolean, val agentName: String? = null) : ScreenRequest {
        companion object {
            private const val NAME_LIMIT = 64

            fun findDisplayName(name: String?): String? {
                val clean = receptor.core.auth.ClientName.parse(name) ?: return null
                val count = minOf(NAME_LIMIT, clean.codePointCount(0, clean.length))
                return clean.substring(0, clean.offsetByCodePoints(0, count)).trimEnd()
            }
        }

        init {
            require(active == (packageName != null))
            require(agentName == null || active && findDisplayName(agentName) == agentName)
            require(packageName == null || ModulePackageName.isValid(packageName))
        }
    }

}

@Serializable
enum class PressKind {
    @SerialName("tap") TAP,
    @SerialName("long") LONG,
    @SerialName("scroll_forward") SCROLL_FORWARD,
    @SerialName("scroll_backward") SCROLL_BACKWARD,
}

@Serializable
enum class ScreenKey {
    @SerialName("back") BACK,
    @SerialName("home") HOME,
    @SerialName("recents") RECENTS,
    @SerialName("notifications") NOTIFICATIONS,
    @SerialName("quick-settings") QUICK_SETTINGS,
    @SerialName("lock") LOCK,
}
