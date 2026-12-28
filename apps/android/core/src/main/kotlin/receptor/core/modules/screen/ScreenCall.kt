package receptor.core.modules.screen

import kotlinx.serialization.KSerializer
import receptor.core.modules.ModuleAbility.Tier
import receptor.core.modules.ModuleCall
import receptor.core.modules.ModuleEvent
import receptor.core.modules.ModuleInterface.Standard
import receptor.core.modules.ModuleMessageJson
import receptor.core.modules.ModuleProtocol
import receptor.core.modules.screen.ScreenReply as Reply
import receptor.core.modules.screen.ScreenRequest as Request

class ScreenCall<Q : Request, A : Reply> private constructor(
    val key: String,
    override val code: Int,
    override val tier: Tier,
    private val request: KSerializer<Q>,
    private val reply: KSerializer<A>,
    private val timeoutMs: Long = ModuleProtocol.CALL_TIMEOUT_MS,
    override val callback: ModuleEvent<out Reply>? = null,
    override val repliesFd: Boolean = false,
) : ModuleCall<Q, A> {
    val takesPendingIntent get() = this == OPEN_CAPTURE || this == OPEN_ACTIVITY
    val maxTimeoutMs get() = timeoutMs
    override val targetInterface get() = Standard.SCREEN

    override fun timeoutMs(args: Q): Long = if (args is Request.WaitFor) args.timeoutMs + WAIT_GRACE_MS else timeoutMs

    fun parseRequest(json: String): Q = ModuleMessageJson.parse(request, json, ModuleProtocol.REQUEST_MAX_BYTES)
    override fun encodeRequest(value: Q): String = ModuleMessageJson.encode(request, value, ModuleProtocol.REQUEST_MAX_BYTES)
    override fun parseReply(json: String, args: Q): A = ModuleMessageJson.parse(reply, json, ModuleProtocol.REPLY_MAX_BYTES).also { validateReply(it, args) }
    fun encodeReply(value: A): String = ModuleMessageJson.encode(reply, value, ModuleProtocol.REPLY_MAX_BYTES)

    private fun validateReply(answer: A, args: Q) {
        when (answer) {
            is Reply.Snapshot -> if (args is Request.Snapshot) {
                requireSnapshotPackages(args.packageName, args.keyboard, answer.nodes, answer.windows)
            }
            is Reply.Screenshot -> if (args is Request.TargetApp) {
                val withFields = answer.windows.filter { it.fields != null }
                require(withFields.singleOrNull()?.packageName == args.packageName)
            }
            is Reply.Match -> if (args is Request.Find) require(answer.node.packageName == args.packageName)
            is Reply.WaitFor -> if (args is Request.WaitFor) {
                require(args.gone == (answer.match == null))
                require(answer.match == null || answer.match.node.packageName == args.packageName)
            }
            else -> Unit
        }
    }

    companion object {
        private const val WAIT_GRACE_MS = 1_000L
        private const val CAPTURE_TIMEOUT_MS = 10_000L
        private const val GESTURE_TIMEOUT_MS = ScreenLimits.GESTURE_MAX_DURATION_MS + 1_000L
        private const val WAIT_TIMEOUT_MS = ScreenLimits.WAIT_MAX_MS + WAIT_GRACE_MS

        val SNAPSHOT = ScreenCall("snapshot", 1, Tier.READ, Request.Snapshot.serializer(), Reply.Snapshot.serializer())
        val PRESS = ScreenCall("press", 2, Tier.ACT, Request.Press.serializer(), Reply.Empty.serializer())
        val GESTURE = ScreenCall("gesture", 3, Tier.ACT, Request.Gesture.serializer(), Reply.Empty.serializer(), GESTURE_TIMEOUT_MS)
        val TYPE = ScreenCall("type", 4, Tier.ACT, Request.Type.serializer(), Reply.Empty.serializer())
        val KEY = ScreenCall("key", 5, Tier.ACT, Request.Key.serializer(), Reply.Empty.serializer())
        val WAIT_FOR = ScreenCall("wait_for", 6, Tier.READ, Request.WaitFor.serializer(), Reply.WaitFor.serializer(), WAIT_TIMEOUT_MS)
        val FIND = ScreenCall("find", 7, Tier.READ, Request.Find.serializer(), Reply.Match.serializer())
        val SCREENSHOT = ScreenCall(
            "screenshot", 8, Tier.READ, Request.TargetApp.serializer(), Reply.Screenshot.serializer(), CAPTURE_TIMEOUT_MS, repliesFd = true,
        )
        val FRONT_APP = ScreenCall("front_app", 9, Tier.READ, Request.Empty.serializer(), Reply.FrontApp.serializer())
        val SHOW_ACTING = ScreenCall(
            "show_acting", 10, Tier.ACT, Request.ShowActing.serializer(), Reply.Empty.serializer(), callback = ScreenEvent.ACTING_STOPPED,
        )
        val WATCH = ScreenCall("watch", 11, Tier.READ, Request.Empty.serializer(), Reply.Empty.serializer(), callback = ScreenEvent.FRONT_CHANGED)

        val PREPARE_PIN = ScreenCall("prepare_pin", 13, Tier.ACT, Request.PreparePin.serializer(), Reply.Empty.serializer())
        val OPEN_CAPTURE = ScreenCall("open_capture", 14, Tier.ACT, Request.Empty.serializer(), Reply.Empty.serializer())

        val OPEN_ACTIVITY = ScreenCall("open_activity", 15, Tier.ACT, Request.TargetApp.serializer(), Reply.Empty.serializer())

        val SETUP_STATUS = ScreenCall("setup_status", 16, Tier.READ, Request.Empty.serializer(), Reply.SetupStatus.serializer())

        val entries = listOf(SNAPSHOT, PRESS, GESTURE, TYPE, KEY, WAIT_FOR, FIND, SCREENSHOT, FRONT_APP, SHOW_ACTING, WATCH, PREPARE_PIN, OPEN_CAPTURE, OPEN_ACTIVITY, SETUP_STATUS)
    }
}
