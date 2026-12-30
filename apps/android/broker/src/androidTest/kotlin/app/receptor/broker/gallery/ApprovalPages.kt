package app.receptor.broker.gallery

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import app.receptor.broker.ApprovalActivity
import app.receptor.broker.BrokerApp
import app.receptor.broker.agents.OwnerPermissions
import app.receptor.broker.approval.Answers
import app.receptor.broker.approval.Approvals
import app.receptor.broker.approval.Detail
import app.receptor.broker.approval.Gone
import app.receptor.broker.approval.RanOutPage
import app.receptor.broker.approval.RequestResult
import app.receptor.broker.approval.RequestScreen
import app.receptor.broker.approval.SignInAnswers
import app.receptor.broker.approval.SignInDraft
import app.receptor.broker.approval.SignInMode
import app.receptor.broker.approval.SignInReplace
import app.receptor.broker.approval.SignInSandbox
import app.receptor.broker.ui.AppAccessRows
import app.receptor.uikit.page.Band
import app.receptor.uikit.theme.ReceptorTheme
import app.receptor.broker.ui.RequestTopBar
import receptor.core.Ids
import receptor.core.abilities.AbilityId
import receptor.core.auth.MatchNumber
import receptor.core.changes.ItemChangeKind
import receptor.core.cli.Description
import receptor.core.features.Features
import receptor.core.policy.AgentMode
import receptor.core.policy.RequestStep

class ApprovalPage(val name: String, val draw: @Composable ApprovalActivity.() -> Unit)

object ApprovalPages {
    private val match = generateSequence(0) { it + 1 }.iterator().let { numbers -> MatchNumber.build(Ids({}, { numbers.next() % it })) }

    private val message = Description("Send a text", listOf("To" to "Sam Example", "Message" to LONG_TEXT))

    private val send = buildRequest(Approvals.Kind.OUTBOUND, "Example Agent wants to send a text", message, action = "receptor texts send", why = LONG_TEXT)

    private val sendAfterReading =
        buildRequest(Approvals.Kind.OUTBOUND, "Example Agent wants to send a text", message, provenance = "This agent just read someone else’s words")

    private val steps = buildRequest(Approvals.Kind.STEP, "Example Agent wants to do 2 things", steps = listOf(
        RequestStep(1, message, "receptor texts send"),
        RequestStep(2, Description("Call someone", listOf("To" to "Sam Example")), "receptor call dial"),
    ))

    private val editContact = buildRequest(Approvals.Kind.ALWAYS, "Example Agent wants to edit a contact", Description(
        "Edit a contact", listOf("Contact" to "Sam Example", "Phone" to "Now: mobile: 0491 570 006\nNew: work: 0491 570 156"), change = ItemChangeKind.EDIT,
    ), action = "receptor contacts edit", why = "Sam has a new number", band = null)

    private val deleteEvent = buildRequest(Approvals.Kind.ALWAYS, "Example Agent wants to delete an event", Description(
        "Delete an event",
        listOf("Event" to "Lunch, Wed 14 Oct 2026", "Applies to" to "Only this event", "Guests" to "2 guests, who may be told", "Calendar" to "Example calendar"),
        change = ItemChangeKind.DELETE,
    ), action = "receptor calendar delete", band = "Can’t be undone")

    private val site = buildRequest(Approvals.Kind.ALLOW_SITE, "Example Agent wants to reach example.com")

    private val workInApp = buildRequest(Approvals.Kind.WORK_IN_APP, "Let Example Agent work in Example App?", Description("Example App"))

    private val signIn = buildRequest(Approvals.Kind.SIGN_IN, "Connect Example Agent?")

    val all: List<ApprovalPage> = listOf(
        ApprovalPage("approval-send") { Request(send) },
        ApprovalPage("approval-warning") { Request(sendAfterReading) },
        ApprovalPage("approval-steps") { Request(steps) },
        ApprovalPage("approval-edit-contact") { Request(editContact) },
        ApprovalPage("approval-delete-event") { Request(deleteEvent) },
        ApprovalPage("approval-site") { Request(site) },
        ApprovalPage("approval-app") { Request(workInApp) { AppAccessRows({ true }) { _, _ -> } } },
        ApprovalPage("approval-sign-in") { SignIn(signIn, SignInDraft.build(hasReplaceable = false)) },
        ApprovalPage("approval-mode") { Mode() },
        ApprovalPage("approval-replace") { Replace(signIn) },
        ApprovalPage("approval-sandbox") {
            SignInSandbox(signIn, SignInDraft(pickedNumber = "27", mode = AgentMode.TRUSTED, showsSandbox = true), null, {}, onRanOut = {}, onBack = {})
        },
        ApprovalPage("approval-gone") { Gone(null) },
        ApprovalPage("approval-expired") { RanOutPage("The request from Example Agent expired", onClose = {}) },
        ApprovalPage("approval-next") { RequestScreen(sendAfterReading, "1 of 2", RequestResult.buildRanOut("Example Agent"), onRanOut = {}) },
    )

    private fun buildRequest(
        kind: Approvals.Kind,
        title: String,
        description: Description? = null,
        action: String = "",
        provenance: String? = null,
        why: String? = null,
        steps: List<RequestStep> = emptyList(),
        band: String? = "Gallery",
    ) = Approvals.Request(
        id = "gallery", kind = kind, connectionId = GalleryAgents.SIGNED_IN, who = "Example Agent", title = title, band = band,
        description = description, action = action, provenance = provenance, why = why, timeoutMs = 0,
        match = match, returnsTo = "example.com", appLabel = "Example App", steps = steps,
        sitePattern = GallerySeed.parseSite("example.com"), clientName = "Example Agent", createdAt = 0,
    )
}

@Composable
private fun ApprovalActivity.Request(r: Approvals.Request, extra: @Composable () -> Unit = {}) = Column {
    RequestTopBar(position = "1 of 2")
    Board {
        r.band?.let { Band(it) }
        Text(r.title, style = ReceptorTheme.type.title, color = ReceptorTheme.colors.text)
        Column { Detail(r, "Careful") }
        extra()
        Column { Answers(r, emptySet(), onProblem = {}) }
    }
}

@Composable
private fun ApprovalActivity.SignIn(r: Approvals.Request, draft: SignInDraft) = Board {
    Text(r.title, style = ReceptorTheme.type.title, color = ReceptorTheme.colors.text)
    Column { Detail(r, null) }
    Column { SignInAnswers(r, draft, onChange = {}, onProblem = {}) }
}

@Composable
private fun ApprovalActivity.Replace(r: Approvals.Request) = Column {
    val agents = OwnerPermissions.listAgents(BrokerApp.of(this@Replace)).take(2)
    val draft = SignInDraft.build(hasReplaceable = true).copy(pickedNumber = "27")
    RequestTopBar(onUp = {})
    Board {
        Text("Is this Example Agent signing in again?", style = ReceptorTheme.type.title, color = ReceptorTheme.colors.text)
        Column { SignInReplace(agents, draft) {} }
        Column { SignInAnswers(r, draft, onChange = {}, onProblem = {}) }
    }
}

@Composable
private fun Mode() = Board {
    Column { SignInMode(Features.BASE, "Example Agent", SignInDraft.build(hasReplaceable = false).withAbility(AbilityId.CONTACTS, isOn = false),
        setOf(AbilityId.NOTIFICATIONS, AbilityId.CONTACTS), { null }) {} }
}
