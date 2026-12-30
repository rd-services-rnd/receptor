package app.receptor.broker.approval

import androidx.compose.runtime.saveable.listSaver
import receptor.core.abilities.AbilityId
import receptor.core.auth.SignInTarget
import receptor.core.policy.AgentMode

internal data class SignInDraft(
    val pickedNumber: String? = null,
    val mode: AgentMode = AgentMode.AT_SIGN_IN,
    val excluded: Set<AbilityId> = emptySet(),
    val showsSandbox: Boolean = false,
    val target: SignInTarget? = SignInTarget.NewAgent,
    val asksReplace: Boolean = false,
    val hasReplaceStep: Boolean = asksReplace,
    val needsNumber: Boolean = true,
) {
    enum class Page { VERIFY, REPLACE, MODE, SANDBOX }

    val page: Page
        get() = when {
            needsNumber && pickedNumber == null -> Page.VERIFY
            asksReplace -> Page.REPLACE
            showsSandbox && mode.settings.code.runsCode -> Page.SANDBOX
            else -> Page.MODE
        }

    fun withAbility(ability: AbilityId, isOn: Boolean): SignInDraft =
        copy(excluded = if (isOn) excluded - ability else excluded + ability)

    fun withAbilities(abilities: Set<AbilityId>, isOn: Boolean): SignInDraft =
        copy(excluded = if (isOn) excluded - abilities else excluded + abilities)

    private val firstPage: Page get() = if (needsNumber) Page.VERIFY else if (hasReplaceStep) Page.REPLACE else Page.MODE

    val hasPreviousPage: Boolean get() = page != firstPage

    fun withPreviousPage(): SignInDraft = when (page) {
        Page.VERIFY -> this
        Page.REPLACE -> copy(pickedNumber = null)
        Page.MODE -> if (hasReplaceStep) copy(asksReplace = true, showsSandbox = false) else copy(pickedNumber = null, showsSandbox = false)
        Page.SANDBOX -> copy(showsSandbox = false)
    }

    fun withNewAgent(): SignInDraft = copy(target = SignInTarget.NewAgent, asksReplace = false)

    companion object {
        private const val FIXED_FIELDS = 8

        fun build(request: Approvals.Request): SignInDraft = when {
            request.retry != null -> buildRetry(request.retry)
            request.isReconnect -> buildReconnect(request.replaceable.single().connection.id)
            else -> build(request.replaceable.isNotEmpty())
        }.copy(needsNumber = request.match != null)

        fun build(hasReplaceable: Boolean): SignInDraft =
            if (hasReplaceable) SignInDraft(target = null, asksReplace = true) else SignInDraft()

        fun buildReconnect(connectionId: String): SignInDraft =
            SignInDraft(target = SignInTarget.Replace(connectionId), asksReplace = true)

        fun buildRetry(retry: SignInRetry): SignInDraft =
            SignInDraft(mode = retry.mode, excluded = retry.excluded, target = SignInTarget.Replace(retry.agent.connection.id))

        val saver = listSaver<SignInDraft, Any>(
            save = {
                val replaceId = (it.target as? SignInTarget.Replace)?.connectionId
                listOf(it.pickedNumber.orEmpty(), it.mode.key, it.showsSandbox, replaceId.orEmpty(), it.asksReplace,
                    it.target == SignInTarget.NewAgent, it.hasReplaceStep, it.needsNumber) +
                    it.excluded.map(AbilityId::key)
            },
            restore = {
                SignInDraft(
                    pickedNumber = (it[0] as String).ifEmpty { null },
                    mode = AgentMode.find(it[1] as String) ?: AgentMode.AT_SIGN_IN,
                    excluded = it.drop(FIXED_FIELDS).mapNotNull { key -> AbilityId.find(key as String) }.toSet(),
                    showsSandbox = it[2] as Boolean,
                    target = if (it[5] as Boolean) SignInTarget.NewAgent else (it[3] as String).ifEmpty { null }?.let(SignInTarget::Replace),
                    asksReplace = it[4] as Boolean,
                    hasReplaceStep = it[6] as Boolean,
                    needsNumber = it[7] as Boolean,
                )
            },
        )
    }
}
