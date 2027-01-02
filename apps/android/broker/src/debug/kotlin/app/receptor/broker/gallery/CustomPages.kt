package app.receptor.broker.gallery

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import app.receptor.broker.BrokerApp
import app.receptor.broker.agents.OwnerPermissions
import app.receptor.broker.modules.InstalledModules
import app.receptor.broker.risk.Risks
import app.receptor.broker.ui.App
import app.receptor.broker.ui.Nav
import app.receptor.broker.ui.Route
import app.receptor.broker.ui.screens.abilities.RiskSharer
import app.receptor.broker.ui.screens.abilities.RiskTurnOnSheet
import receptor.core.auth.Connection
import receptor.core.policy.AgentMode
import receptor.core.policy.AgentRecord
import receptor.core.policy.CodeAccess
import receptor.core.policy.ModeChoice
import receptor.core.policy.RiskyAbilityId
import receptor.core.policy.RiskyShare
import receptor.core.prefs.StoredKey.Family
import receptor.core.sandbox.SandboxAssignment
import receptor.core.sandbox.SandboxSlot

internal fun listCustomPages(): List<GalleryPage> = listOf(
    GalleryPage("sheet-risk-with-agents") { RiskWithAgents() },
    GalleryPage("custom-with-modules") { CustomWithModules() },
)

private val offForPhone = setOf(RiskyAbilityId.UNLOCK_PIN)

private fun buildCustomRecord(riskyAbilities: Set<RiskyAbilityId>) = AgentRecord(
    ModeChoice.Custom,
    AgentMode.CAREFUL.settings.copy(canUseAnyApp = true, code = CodeAccess.OFFLINE, riskyAbilities = riskyAbilities),
)

@Composable
private fun RiskWithAgents() = Beneath {
    val sharers = remember {
        listOf(
            RiskSharer(buildAgent("Example Agent", buildCustomRecord(emptySet())), RiskyShare.Use.CHOSEN_BY_OWNER),
            RiskSharer(buildAgent("Example Helper", buildCustomRecord(emptySet())), RiskyShare.Use.CHOSEN_BY_OWNER),
            RiskSharer(buildAgent("Example Assistant", AgentRecord.build(AgentMode.FULL_ACCESS)), RiskyShare.Use.GIVEN_BY_MODE),
        )
    }
    val choices = remember { mutableStateMapOf("Example Agent" to true, "Example Helper" to false) }
    RiskTurnOnSheet(
        Risks.Switch.READ_CODES, sharers, choices,
        onChoose = { connectionId, isChosen -> choices[connectionId] = isChosen },
        needsPin = false,
        isEnabled = true,
        onDismiss = {},
        onConfirm = {},
    )
}

private fun buildAgent(name: String, record: AgentRecord) =
    OwnerPermissions.Agent(Connection(name, name, name, redirectUri = "https://example.com/callback", grant = name, createdAt = 1, lastUsedAt = 1), record)

@Composable
private fun CustomWithModules() {
    val app = BrokerApp.of(LocalContext.current)
    val restore = remember { replaceWithModules(app) }
    DisposableEffect(restore) { onDispose { restore() } }
    val nav = remember { Nav().apply { reset(Route.Custom(GalleryAgents.SIGNED_IN)) } }
    App(app, nav, tick = 0)
}

private fun replaceWithModules(app: BrokerApp): () -> Unit {
    val agentId = GalleryAgents.SIGNED_IN
    val modules = app.modules
    val record = requireNotNull(app.prefs.findAgent(agentId))
    val switches = RiskyAbilityId.entries.associate { Family.RISK.toKey(it.key) to app.db.find(Family.RISK.toKey(it.key)) }
    setModules(app, DemoModules.buildApproved())
    RiskyAbilityId.entries.forEach { app.db.save(Family.RISK.toKey(it.key), if (it in offForPhone) "0" else "1") }
    check(app.prefs.saveAgent(agentId, buildCustomRecord(setOf(RiskyAbilityId.READ_CODES, RiskyAbilityId.SETTINGS, RiskyAbilityId.SELF_APPROVE))))
    app.sandboxStore.save(agentId, SandboxAssignment(SandboxSlot.OFFLINE1, uid = 1, id = "gallery-sandbox"))
    return {
        app.sandboxStore.delete(agentId)
        check(app.prefs.saveAgent(agentId, record))
        switches.forEach { (key, value) -> if (value == null) app.db.delete(key) else app.db.save(key, value) }
        setModules(app, modules)
    }
}

private fun setModules(app: BrokerApp, modules: InstalledModules) =
    BrokerApp::class.java.getDeclaredField("modules").apply { isAccessible = true }.set(app, modules)
