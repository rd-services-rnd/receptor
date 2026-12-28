package receptor.core.modules

@ConsistentCopyVisibility
data class ModuleAbility internal constructor(
    val id: String,
    val title: String,
    val description: String,
    val target: ModuleInterface,
    val tier: Tier,
) {
    enum class Tier(val key: String) {
        READ("read"),
        ACT("act"),
        OUTBOUND("outbound"),
    }
}
