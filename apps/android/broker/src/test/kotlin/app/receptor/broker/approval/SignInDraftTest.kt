package app.receptor.broker.approval

import app.receptor.broker.agents.OwnerPermissions
import app.receptor.broker.R
import app.receptor.broker.StringsXml
import androidx.compose.runtime.saveable.SaverScope
import receptor.core.abilities.AbilityId
import receptor.core.auth.Connection
import receptor.core.auth.SignInTarget
import receptor.core.policy.AgentMode
import receptor.core.policy.AgentRecord
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class SignInDraftTest {
    @Test
    fun `sign-in asks for the number before choosing a mode and defaults to read only`() {
        val draft = SignInDraft()
        assertEquals(SignInDraft.Page.VERIFY, draft.page)
        assertEquals(AgentMode.READ_ONLY, draft.mode)
        assertEquals(SignInDraft.Page.MODE, draft.copy(pickedNumber = "27").page)
    }

    @Test
    fun `a request made on this phone skips the number and keeps every later choice`() {
        val draft = SignInDraft(needsNumber = false)
        assertEquals(SignInDraft.Page.MODE, draft.page)
        assertEquals(AgentMode.READ_ONLY, draft.mode)
        assertEquals(SignInDraft.Page.MODE, draft.withPreviousPage().page)
    }

    @Test
    fun `a sign-in with signed-out agents of its app asks first and chooses none`() {
        val draft = SignInDraft.build(hasReplaceable = true)

        assertEquals(SignInDraft.Page.VERIFY, draft.page)
        assertEquals(SignInDraft.Page.REPLACE, draft.copy(pickedNumber = "27").page)
        assertNull(draft.target)
        assertNull(draft.copy(pickedNumber = "27").target)
    }

    @Test
    fun `a reconnect names its agent and stays one step`() {
        val draft = SignInDraft.buildReconnect("recent").copy(pickedNumber = "27")

        assertEquals(SignInTarget.Replace("recent"), draft.target)
        assertEquals(SignInDraft.Page.REPLACE, draft.page)
    }

    @Test
    fun `a retry goes from the number to the short review with the last choices filled in`() {
        val agent = OwnerPermissions.Agent(Connection("old", "client", "Claude", "", "grant", 0, 0), AgentRecord.build(AgentMode.CAREFUL))
        val retry = checkNotNull(SignInRetry.build(agent, SignInOffer(AbilityId.FILES), excluded = setOf(AbilityId.FILES)))
        val draft = SignInDraft.buildRetry(retry).copy(pickedNumber = "27")

        assertEquals(SignInDraft.Page.MODE, draft.page)
        assertEquals(AgentMode.CAREFUL, draft.mode)
        assertEquals(setOf(AbilityId.FILES), draft.excluded)
        assertEquals(SignInTarget.Replace("old"), draft.target)
        assertEquals(SignInDraft.Page.VERIFY, draft.withPreviousPage().page)
    }

    @Test
    fun `an agent that can run code is reconnected as it is instead of reviewed again`() {
        val agent = OwnerPermissions.Agent(Connection("old", "client", "Claude", "", "grant", 0, 0), AgentRecord.build(AgentMode.TRUSTED))
        assertNull(SignInRetry.build(agent, offer = null, excluded = emptySet()))
    }

    @Test
    fun `every step after the number leads back to the one before it and keeps the choices`() {
        val sandbox = SignInDraft.build(hasReplaceable = true).copy(pickedNumber = "27").withNewAgent()
            .copy(mode = AgentMode.TRUSTED, showsSandbox = true)
        val mode = sandbox.withPreviousPage()
        val replace = mode.withPreviousPage()
        val verify = replace.withPreviousPage()

        assertEquals(
            listOf(SignInDraft.Page.SANDBOX, SignInDraft.Page.MODE, SignInDraft.Page.REPLACE, SignInDraft.Page.VERIFY),
            listOf(sandbox, mode, replace, verify).map { it.page },
        )
        assertEquals(AgentMode.TRUSTED, verify.mode)
        assertNull(verify.pickedNumber)
        assertFalse(verify.hasPreviousPage)
    }

    @Test
    fun `without signed-out agents the mode leads back to the number`() {
        val mode = SignInDraft.build(hasReplaceable = false).copy(pickedNumber = "27")

        assertEquals(SignInDraft.Page.VERIFY, mode.withPreviousPage().page)
    }

    @Test
    fun `a sign-in without signed-out agents of its app goes straight to the mode`() {
        val draft = SignInDraft.build(hasReplaceable = false)

        assertEquals(SignInDraft.Page.MODE, draft.copy(pickedNumber = "27").page)
        assertEquals(SignInTarget.NewAgent, draft.target)
    }

    @Test
    fun `choosing a new agent leaves the replace step for the mode and sandbox pages`() {
        val chosen = SignInDraft.build(hasReplaceable = true).copy(pickedNumber = "27", target = SignInTarget.NewAgent).withNewAgent()

        assertEquals(SignInDraft.Page.MODE, chosen.page)
        assertEquals(SignInTarget.NewAgent, chosen.target)
        assertEquals(SignInDraft.Page.SANDBOX, chosen.copy(mode = AgentMode.TRUSTED, showsSandbox = true).page)
    }

    @Test
    fun `a saved draft comes back with its replace choice`() {
        val scope = SaverScope { true }
        listOf(
            SignInDraft.build(hasReplaceable = true),
            SignInDraft.build(hasReplaceable = true).copy(pickedNumber = "27", target = SignInTarget.Replace("older")),
            SignInDraft.build(hasReplaceable = true).copy(pickedNumber = "27").withNewAgent().copy(mode = AgentMode.CAREFUL)
                .withAbility(AbilityId.FILES, isOn = false),
            SignInDraft(),
        ).forEach { draft ->
            val saved = with(SignInDraft.saver) { scope.save(draft) }
            assertEquals(draft, SignInDraft.saver.restore(requireNotNull(saved)))
        }
    }

    @Test
    fun `only verified sign-ins in a code mode can show sandbox setup`() {
        val codeModes = setOf(AgentMode.TRUSTED, AgentMode.AUTOPILOT, AgentMode.FULL_ACCESS)
        val draft = SignInDraft(pickedNumber = "27")

        AgentMode.entries.forEach { mode ->
            assertEquals(SignInDraft.Page.MODE, draft.copy(mode = mode).page)
            val next = draft.copy(mode = mode, showsSandbox = true)
            assertEquals(if (mode in codeModes) SignInDraft.Page.SANDBOX else SignInDraft.Page.MODE, next.page)
            assertEquals(SignInDraft.Page.VERIFY, next.copy(pickedNumber = null).page)
        }
    }

    @Test
    fun `clear all turns off what the phone shares and select all turns it back on`() {
        val shared = setOf(AbilityId.NOTIFICATIONS, AbilityId.FILES)
        val cleared = SignInDraft().withAbility(AbilityId.FILES, isOn = false).withAbilities(shared, isOn = false)
        assertEquals(shared, cleared.excluded)
        assertEquals(emptySet(), cleared.withAbilities(shared, isOn = true).excluded)
    }

    @Test
    fun `connecting writes only the narrowed abilities for the new connection`() {
        val draft = SignInDraft(pickedNumber = "27", mode = AgentMode.CAREFUL)
            .withAbility(AbilityId.NOTIFICATIONS, isOn = false)
            .withAbility(AbilityId.SCREEN, isOn = false)
            .withAbility(AbilityId.FILES, isOn = false)
            .withAbility(AbilityId.SCREEN, isOn = true)
        val records = mutableMapOf("old" to AgentRecord.build(AgentMode.READ_ONLY))
        val abilities = mutableMapOf(("old" to AbilityId.LOCATION) to false)
        OwnerPermissions.saveInitialAgent("new", draft.mode, draft.excluded,
            saveRecord = { id, record -> records[id] = record },
            setAbility = { id, ability, on -> abilities[id to ability] = on },
        )

        assertEquals(mapOf("old" to AgentRecord.build(AgentMode.READ_ONLY), "new" to AgentRecord.build(AgentMode.CAREFUL)), records)
        assertEquals(mapOf(
            ("old" to AbilityId.LOCATION) to false,
            ("new" to AbilityId.NOTIFICATIONS) to false,
            ("new" to AbilityId.FILES) to false,
        ), abilities)
    }

    @Test
    fun `shared ability and sandbox labels use the wireframe copy`() {
        assertEquals("Shared abilities", StringsXml.getText(R.string.approval_shared_abilities))
        assertEquals("Set up sandbox", StringsXml.getText(R.string.approval_set_up_sandbox))
        assertEquals("Runs code offline, apart from other agents.", StringsXml.getText(R.string.approval_sandbox_offline_line))
        assertEquals("Connect", StringsXml.getText(R.string.approval_sandbox_reuse_connect))
        assertEquals("Choose another mode", StringsXml.getText(R.string.approval_sandbox_other_mode))
    }

    @Test
    fun `the replace step asks whether the app is signing in again`() {
        assertEquals("Is this Claude Code signing in again?", StringsXml.getText(R.string.approval_replace_title).format("Claude Code"))
        assertEquals("Signed out · Careful · signed in 3 Dec", StringsXml.getText(R.string.approval_replace_line_dated).format("Careful", "3 Dec"))
        assertEquals("Add a new agent", StringsXml.getText(R.string.approval_replace_add_agent))
        assertEquals("Reconnect Work laptop", StringsXml.getText(R.string.approval_reconnect).format("Work laptop"))
    }
}
