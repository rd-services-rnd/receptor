import ReceptorCore
import Testing
@testable import Receptor

struct RequestNoticeTests {
    private func buildAsk(
        agentName: String = "Claude",
        command: IosCommand = .contactsSearch,
        change: ChangePreview? = nil
    ) -> CommandAsk {
        CommandAsk(
            id: "r1",
            question: OwnerQuestion(
                command: command,
                abilities: [command.ability].compactMap { $0 },
                requestLine: "receptor contacts search Kate",
                auditLine: "receptor contacts search Kate",
                change: change
            ),
            caller: CommandCaller(connectionId: "c1", agentName: agentName, deadline: CallDeadline(arrivedAtMs: 0))
        )
    }

    @Test func aNoticeNamesTheAgentAndWhatItWants() {
        let notice = RequestNotice.build(buildAsk(), deviceNoun: "phone")

        #expect(notice == RequestNotice(id: "r1", title: "Claude", body: "Wants to search contacts. Answer within a minute."))
    }

    @Test func aNoticeShowsHiddenCharactersInTheAgentsName() {
        let notice = RequestNotice.build(buildAsk(agentName: "Cla\u{202E}ude\n"), deviceNoun: "phone")

        #expect(notice.title == "Cla⟨U+202E⟩ude⟨U+000A⟩")
    }

    @Test(arguments: [("phone", "This leaves the phone."), ("iPad", "This leaves the iPad.")])
    func aSendNoticeSaysItLeavesTheDevice(deviceNoun: String, lead: String) {
        let notice = RequestNotice.build(buildAsk(command: .filesShare), deviceNoun: deviceNoun)

        #expect(notice.body == "Wants to send a file. \(lead) Answer within a minute.")
    }

    @Test(arguments: [
        (IosCommand.filesShare, ["Leaves this phone"]),
        (.photosSave, []),
        (.contactsSearch, []),
    ])
    func onlyARequestThatLeavesTheDeviceShowsTheBand(command: IosCommand, bands: [String]) {
        #expect(RequestMarks.listTexts(buildAsk(command: command), deviceNoun: "phone") == bands)
    }

    @Test func aDeleteRequestStillSaysItCannotBeUndone() {
        let change = ChangePreview(kind: .delete, item: "Dentist", rows: [])
        #expect(RequestMarks.listTexts(buildAsk(command: .calendarDelete, change: change), deviceNoun: "phone") == ["Can’t be undone"])
    }

    @Test func aChangeOnTheDeviceDoesNotSayItLeavesIt() {
        let change = ChangePreview(kind: .add, item: "Sam Lee", rows: [])
        #expect(RequestNotice.build(buildAsk(change: change), deviceNoun: "phone").body
            == "Wants to search contacts. Answer within a minute.")
    }

    @Test(arguments: [
        (IosCommand.healthWrite, ChangeKind.add, 1, "Wants to add an Apple Health entry"),
        (.healthWrite, .edit, 1, "Wants to change an Apple Health entry"),
        (.healthWrite, .add, 3, "Wants to add 3 Apple Health entries"),
        (.healthDelete, .delete, 1, "Wants to delete an Apple Health entry"),
        (.healthDelete, .delete, 20, "Wants to delete 20 Apple Health entries"),
    ])
    func anAppleHealthRequestSaysWhatChangesAndHowMany(command: IosCommand, kind: ChangeKind, count: Int, ask: String) {
        let change = ChangePreview(kind: kind, item: "weight", rows: [], count: count)
        let notice = RequestNotice.build(buildAsk(command: command, change: change), deviceNoun: "phone")
        #expect(notice.title == "Claude")
        #expect(notice.body == "\(ask). Answer within a minute.")
    }

    @Test(arguments: [
        (true, "r1", false),
        (true, nil, true),
        (true, "r0", true),
        (false, "r1", true),
    ] as [(Bool, String?, Bool)])
    func aNoticeIsPostedOnlyWhenTheSheetIsNotInFront(isActive: Bool, shownAskId: String?, shouldPost: Bool) {
        #expect(RequestNotice.shouldPost(isActive: isActive, shownAskId: shownAskId, requestId: "r1") == shouldPost)
    }
}
