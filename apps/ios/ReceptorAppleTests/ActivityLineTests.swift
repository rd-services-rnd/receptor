import ReceptorCore
import ReceptorProtocol
import Testing
@testable import Receptor

@MainActor
struct ActivityLineTests {
    private func buildTitle(actor: String, action: String, detail: String, outcome: String) -> String {
        let audit = AuditLog(store: InMemoryAuditStore(), clock: FixedClock(nowValueMs: 1))
        audit.record(actor: actor, action: action, detail: detail, outcome: outcome)
        let entry = audit.recent(limit: 1)[0]
        return ActivityLine.build(entry, agentName: "Claude").title
    }

    @Test(arguments: [
        (OAuthAuditAction.signInHandedBack, AuditLog.okOutcome, "Approved a sign-in"),
        (.signInHandedBack, "declined", "Declined a sign-in"),
        (.signInToken, AuditLog.okOutcome, "Agent signed in"),
        (.signInToken, "refused", "A sign-in didn’t finish"),
    ])
    func aSignInSaysWhatHappened(action: OAuthAuditAction, outcome: String, title: String) {
        #expect(buildTitle(actor: OwnerAuditAction.ownerActor, action: action.rawValue, detail: "Claude", outcome: outcome) == title)
    }

    @Test func anAgentsOwnPageLeavesItsNameOffEachRow() {
        let done = ActivityLine(title: "Saved", who: "Claude", detail: "", outcomeNote: nil, isWorthALook: false, symbolName: "photo")
        let refused = ActivityLine(title: "Saved", who: "Claude", detail: "", outcomeNote: "Refused", isWorthALook: true, symbolName: "photo")
        #expect(done.buildSubtitle(isWhoShown: true) == "Claude")
        #expect(done.buildSubtitle(isWhoShown: false) == nil)
        #expect(refused.buildSubtitle(isWhoShown: true) == "Claude · Refused")
        #expect(refused.buildSubtitle(isWhoShown: false) == "Refused")
    }

    @Test(arguments: ["phone", "iPad"])
    func removalNamesTheDeviceAndWhoRemovedIt(noun: String) {
        let audit = AuditLog(store: InMemoryAuditStore(), clock: FixedClock(nowValueMs: 1))
        func line(_ actor: String) -> ActivityLine {
            audit.record(actor: actor, action: "hosted.give_up", detail: "p1.example.net")
            return ActivityLine.build(audit.recent(limit: 1)[0], agentName: nil, deviceNoun: noun)
        }
        let owner = line(OwnerAuditAction.ownerActor)
        #expect(owner.title == "Removed this \(noun) from Receptor")
        #expect(owner.who == "You")
        let server = line("system")
        #expect(server.title == "Receptor’s servers removed this \(noun)")
        #expect(server.who == "Receptor")
    }

    @Test func aSavedEntryShowsItsHiddenCharactersAsCodes() {
        let audit = AuditLog(store: InMemoryAuditStore(), clock: FixedClock(nowValueMs: 1))
        let spaces = String(repeating: " ", count: 50)
        audit.record(actor: "c1", action: OwnerAuditAction.filesDownload.key, detail: "a\u{202E}b.pdf\nSent")
        audit.record(actor: "c1", action: OwnerAuditAction.cmd.key, detail: "receptor\(spaces)contacts search Kate")
        let entries = audit.recent(limit: 2)
        let sent = ActivityLine.build(entries[1], agentName: "Cla\u{200B}ude")
        let search = ActivityLine.build(entries[0], agentName: nil)

        #expect(sent.title == "Sent a⟨U+202E⟩b.pdf⟨U+000A⟩Sent")
        #expect(sent.who == "Cla⟨U+200B⟩ude")
        #expect(sent.detail == "a⟨U+202E⟩b.pdf\nSent")
        #expect(search.title == "Searched contacts")
        #expect(search.detail == "receptor⟨U+0020 × 50⟩contacts search Kate")
        #expect(entries[1].detail == "a\u{202E}b.pdf\nSent")
    }

    @Test(arguments: [
        ("photos.search_on", "photo subject search", "Turned on photo subject search"),
        ("photos.search_off", "photo text search", "Turned off photo text search"),
        ("photos.index_clear", "1 MB", "Cleared the photo search index"),
        ("cmd", "receptor photos sheet p0 p1", "Made a photo contact sheet"),
        ("cmd", "receptor photos subjects", "Checked photo subjects"),
    ])
    func photoSearchTitles(action: String, detail: String, expected: String) {
        let actor = action == "cmd" ? "c1" : OwnerAuditAction.ownerActor
        #expect(buildTitle(actor: actor, action: action, detail: detail, outcome: AuditLog.okOutcome) == expected)
    }

    @Test func aViewNamesTheFileItShowed() {
        let shown = buildTitle(actor: "c1", action: McpToolName.view.rawValue, detail: "out/a.png", outcome: AuditLog.okOutcome)
        let refused = buildTitle(actor: "c1", action: McpToolName.view.rawValue, detail: "files/b.txt", outcome: RefusalReason.declined.key)

        #expect(shown == "Viewed out/a.png")
        #expect(refused == "Couldn’t view files/b.txt")
    }

    @Test(arguments: [
        (OwnerAuditAction.contactsAdd, "Sam Lee", AuditLog.okOutcome, "Added a contact: Sam Lee"),
        (.contactsDelete, "Sam Lee", AuditLog.okOutcome, "Deleted a contact: Sam Lee"),
        (.calendarDelete, "Dentist", AuditLog.okOutcome, "Deleted an event: Dentist"),
        (.remindersComplete, "Buy milk", RefusalReason.declined.key, "Couldn’t complete a reminder: Buy milk"),
        (.calendarEdit, "", RefusalReason.notFound.key, "Couldn’t edit an event"),
        (.healthWrite, "weight", AuditLog.okOutcome, "Added to Apple Health: weight"),
        (.healthDelete, "nutrition", RefusalReason.declined.key, "Couldn’t delete from Apple Health: nutrition"),
    ])
    func aChangeNamesTheItem(action: OwnerAuditAction, item: String, outcome: String, title: String) {
        #expect(buildTitle(actor: "c1", action: action.key, detail: item, outcome: outcome) == title)
    }

    @Test(arguments: [
        ("receptor health summary steps --days 30", AuditLog.okOutcome, "Read an Apple Health summary"),
        ("receptor health chart steps", AuditLog.okOutcome, "Made an Apple Health chart"),
        ("receptor health chart steps", RefusalReason.unavailable.key, "Couldn’t make an Apple Health chart"),
    ])
    func aHealthSummaryOrChartIsNamedWithoutAValue(line: String, outcome: String, title: String) {
        #expect(buildTitle(actor: "c1", action: OwnerAuditAction.cmd.key, detail: line, outcome: outcome) == title)
    }

    @Test func theOwnersChangeChoiceIsNamed() {
        let on = buildTitle(actor: OwnerAuditAction.ownerActor, action: OwnerAuditAction.changesOn.key, detail: "Claude", outcome: AuditLog.okOutcome)
        let off = buildTitle(actor: OwnerAuditAction.ownerActor, action: OwnerAuditAction.changesOff.key, detail: "Claude", outcome: AuditLog.okOutcome)

        #expect(on == "Let Claude ask to make changes")
        #expect(off == "Stopped Claude asking to make changes")
    }

    @Test func aFetchedFileNamesTheDeviceItCameFrom() {
        let received = buildTitle(actor: "c1", action: OwnerAuditAction.filesFetch.key, detail: "tablet", outcome: AuditLog.okOutcome)
        let failed = buildTitle(actor: "c1", action: OwnerAuditAction.filesFetch.key, detail: "tablet", outcome: FilesFetchRun.failedOutcome)

        #expect(received == "Received a file from tablet")
        #expect(failed == "Couldn’t receive a file from tablet")
    }

    @Test(arguments: [
        (OwnerAuditAction.filesDownload, "a.pdf", AuditLog.okOutcome, "Sent a.pdf"),
        (.filesDownload, "a.pdf", "failed", "Didn’t finish sending a.pdf"),
        (.filesUpload, "a.pdf", AuditLog.okOutcome, "Received a.pdf"),
        (.filesEnded, "Claude", AuditLog.okOutcome, "Ended file links for Claude"),
        (.filesDownloadHeld, "Claude", AuditLog.okOutcome, "Download refused while Claude was paused"),
        (.filesRequest, "invoices", AuditLog.okOutcome, "Asked for a folder or file"),
        (.filesRequest, "Claude", CommandAskAnswer.declined.auditOutcome, "Didn’t share a folder or file with Claude"),
        (.permsRequest, "calendar: to plan the week", AuditLog.okOutcome, "Asked to use an ability"),
        (.permsRequest, "Claude", CommandAskAnswer.declined.auditOutcome, "Didn’t turn on what Claude asked for"),
        (.filesShareOn, "Claude: Invoices", AuditLog.okOutcome, "Shared Invoices with Claude"),
        (.filesShareOff, "Claude: Invoices", AuditLog.okOutcome, "Stopped sharing Invoices with Claude"),
        (.filesShareOn, "\(ActivityLine.deviceScope): Invoices", AuditLog.okOutcome, "Added Invoices"),
        (.filesShareOff, "\(ActivityLine.deviceScope): Invoices", AuditLog.okOutcome, "Removed Invoices"),
    ])
    func sharingAndSendingSayWhatHappened(action: OwnerAuditAction, detail: String, outcome: String, title: String) {
        #expect(buildTitle(actor: "c1", action: action.key, detail: detail, outcome: outcome) == title)
    }

    @Test func aLinkTheOwnerEndedSaysItWasOne() {
        let ended = buildTitle(
            actor: OwnerAuditAction.ownerActor,
            action: OwnerAuditAction.filesEnded.key,
            detail: "Claude",
            outcome: AuditLog.okOutcome
        )

        #expect(ended == "Ended a file link for Claude")
    }

    @Test(arguments: [
        (OwnerAuditAction.remotePause, "your dashboard", AuditLog.okOutcome, "Paused everything (from your dashboard)"),
        (.remotePauseAgent, "Claude", AuditLog.okOutcome, "Paused Claude (from your dashboard)"),
        (.remotePauseAgent, "c9", RemoteNarrowing.noSuchConnectionOutcome, "Your dashboard tried to pause an unknown connection"),
        (.remoteRevoke, "Claude (c1)", AuditLog.okOutcome, "Disconnected Claude (from your dashboard)"),
        (.remoteRevoke, "c9", RemoteNarrowing.noSuchConnectionOutcome, "Your dashboard tried to disconnect an unknown connection"),
        (.remoteDisconnectAll, "", AuditLog.okOutcome, "Disconnected everything (from your dashboard)"),
    ])
    func aDashboardNarrowingSaysItCameFromTheDashboard(action: OwnerAuditAction, detail: String, outcome: String, title: String) {
        #expect(buildTitle(actor: OwnerAuditAction.ownerActor, action: action.key, detail: detail, outcome: outcome) == title)
    }

    @Test(arguments: [
        (OwnerAuditAction.gatewaySignIn, "owner@example.com", AuditLog.okOutcome, "Linked Receptor to owner@example.com"),
        (.gatewaySignIn, "owner@example.com", GatewaySignIn.declinedOutcome, "Didn’t link Receptor to owner@example.com"),
    ])
    func aReceptorAddressChangeNamesTheAccount(action: OwnerAuditAction, detail: String, outcome: String, title: String) {
        #expect(buildTitle(actor: OwnerAuditAction.ownerActor, action: action.key, detail: detail, outcome: outcome) == title)
    }

    @Test(arguments: [
        (CommandAskAnswer.approved, "Allowed Claude to search contacts"),
        (.declined, "Didn’t allow Claude to search contacts"),
        (.noAnswer, "Missed Claude’s request to search contacts"),
    ])
    func anOwnersAnswerSaysWhatWasAskedAndHowItEnded(answer: CommandAskAnswer, title: String) {
        let line = buildTitle(
            actor: OwnerAuditAction.ownerActor,
            action: OwnerAuditAction.confirm.key,
            detail: "Claude: receptor contacts search Kate",
            outcome: answer.auditOutcome
        )

        #expect(line == title)
    }
}
