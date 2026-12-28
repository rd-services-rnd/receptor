package receptor.core.modules

interface ModuleCall<Q, A> {
    val code: Int
    val tier: ModuleAbility.Tier
    val targetInterface: ModuleInterface.Standard
    val callback: ModuleEvent<*>?
    val repliesFd: Boolean get() = false

    fun timeoutMs(args: Q): Long
    fun encodeRequest(value: Q): String
    fun parseReply(json: String, args: Q): A
}
