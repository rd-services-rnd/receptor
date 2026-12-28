package app.receptor.broker.gallery

import androidx.compose.runtime.Composable
import app.receptor.broker.modules.DiscoveredPackage
import app.receptor.broker.modules.InstalledModule
import app.receptor.broker.modules.ModuleApproval
import app.receptor.broker.modules.ModuleCandidate
import app.receptor.broker.ui.screens.module.ModulePage
import app.receptor.broker.ui.screens.module.ModulePageActions
import app.receptor.broker.ui.screens.module.ModulePageState
import app.receptor.broker.modules.ModuleRow
import receptor.core.modules.DeclarationResult
import receptor.core.modules.ModuleChange
import receptor.core.modules.ModuleDeclaration
import receptor.core.modules.ModuleInterface
import androidx.compose.ui.platform.LocalContext
import app.receptor.broker.ui.getStringWithArgs
import app.receptor.broker.ui.screens.home.buildModuleUpdatesBanner
import app.receptor.broker.ui.screens.module.ModuleUpdate
import app.receptor.uikit.page.Banner
import receptor.core.modules.ModuleStatus

private const val DECLARATION = """{"version":1,"id":"com.example.module","interfaces":["texts/1"],"abilities":[
    {"id":"texts","title":"Texts","description":"Agents can read and send texts.","interface":"texts/1","tier":"outbound"}]}"""

private val permissions = listOf("android.permission.POST_NOTIFICATIONS", "android.permission.READ_SMS", "android.permission.SEND_SMS")

private val approvedSigners = setOf("a".repeat(64))
private val otherSigners = setOf("b".repeat(64))

private val unchanged = ModuleChange(
    hasChangedId = false,
    hasChangedSlot = false,
    newInterfaces = emptySet(),
    abilitiesNeedingApproval = emptySet(),
)

internal fun listModulePages(): List<GalleryPage> = listOf(
    GalleryPage("module-off") { ExampleModule(ModuleStatus.Off, isApproved = false) },
    GalleryPage("module-text-changed") { ExampleModule(ModuleStatus.NeedsReapproval(unchanged.copy(needsSettingsReview = true)), serving = setOf(ModuleInterface.Standard.TEXTS.version)) },
    GalleryPage("module-access-changed") { ExampleModule(ModuleStatus.NeedsReapproval(unchanged.copy(newPermissions = permissions.toSet()))) },
    GalleryPage("module-update-cards") { UpdateCards() },
    GalleryPage("module-developer-changed") { ExampleModule(ModuleStatus.Blocked, signers = otherSigners) },
)

@Composable
private fun UpdateCards() = Board {
    val context = LocalContext.current
    val screen = ModuleUpdate("com.example.screen", "Receptor Screen", isOff = false, setOf("com.example.screen"))
    val texts = ModuleUpdate("com.example.texts", "Receptor Texts", isOff = false, setOf("com.example.texts"))
    listOf(listOf(screen), listOf(screen.copy(isOff = true)), listOf(screen, texts)).forEach { updates ->
        val card = buildModuleUpdatesBanner(updates, review = {}, dismiss = {}, context::getStringWithArgs)
        Banner(card.title, text = card.text, tone = card.tone, actions = card.actions)
    }
}

@Composable
private fun ExampleModule(status: ModuleStatus, isApproved: Boolean = true, signers: Set<String> = approvedSigners, serving: Set<ModuleInterface> = emptySet()) {
    val pkg = DiscoveredPackage("com.example.module", "Example module", signers, permissions, hasInternet = false, installedAtMs = 1, updatedAtMs = 1)
    val candidate = ModuleCandidate(pkg, DeclarationResult.Valid(ModuleDeclaration.parse(DECLARATION)), signers)
    val module = InstalledModule(candidate, status, isApproved, serving, approvedSignerDigests = if (isApproved) approvedSigners else emptySet())
    ModulePage(
        ModulePageState(ModuleRow(module, listOf(module)), listOf(module), ModuleApproval(candidate, emptyList())),
        ModulePageActions(onUp = {}, findRefusal = { null }, approve = {}, turnOff = {}, openAppInfo = {}, openModule = {}),
        controls = {},
    )
}
