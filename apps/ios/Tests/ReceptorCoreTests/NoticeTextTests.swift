import Testing
@testable import ReceptorCore

struct NoticeTextTests {
    @Test(arguments: [
        (IosCommand.contactsAdd, ChangeKind.add, "Wants to add a contact."),
        (.contactsEdit, .edit, "Wants to edit a contact."),
        (.calendarAdd, .add, "Wants to add an event."),
        (.calendarEdit, .edit, "Wants to edit an event."),
        (.contactsDelete, .delete, "Wants to delete a contact."),
        (.calendarDelete, .delete, "Wants to delete an event."),
        (.remindersAdd, .add, "Wants to add a reminder."),
        (.remindersEdit, .edit, "Wants to edit a reminder."),
        (.remindersComplete, .edit, "Wants to complete a reminder."),
        (.remindersDelete, .delete, "Wants to delete a reminder."),
    ])
    func aChangeSaysWhatTheAgentWantsAndNotThatItLeaves(command: IosCommand, kind: ChangeKind, ask: String) {
        let change = ChangePreview(kind: kind, item: "Dentist", rows: [])
        #expect(NoticeText.buildRequest(command, change: change, deviceNoun: "phone") == "\(ask) Answer within a minute.")
    }

    @Test(arguments: ["phone", "iPad"])
    func sendingAFileSaysItLeavesTheDevice(deviceNoun: String) {
        #expect(NoticeText.buildRequest(.filesShare, change: nil, deviceNoun: deviceNoun)
            == "Wants to send a file. This leaves the \(deviceNoun). Answer within a minute.")
    }

    @Test func savingToPhotosNeverSaysItLeavesTheDevice() {
        #expect(NoticeText.buildRequest(.photosSave, change: nil, deviceNoun: "phone")
            == "Wants to save to Photos. Answer within a minute.")
    }

    @Test func onlyASendAndAShortcutLeaveTheDevice() {
        #expect(IosCommand.allCases.filter(\.leavesDevice) == [.filesShare, .shortcutsRun])
    }

    @Test func aFileRequestQuotesTheAgentsWordsAndSetsNoMinute() throws {
        let words = try RequestWords.parse("this year's “invoices”")
        #expect(NoticeText.buildFileRequest(words)
            == "Wants to read a folder or file you choose: “this year's 'invoices'”")
    }

    @Test(arguments: [
        (false, "Wants to do 3 things. Answer within a minute."),
        (true, "Wants to do 3 things. This leaves the phone. Answer within a minute."),
    ])
    func aBatchNoticeSaysWhetherAnyStepLeavesTheDevice(leavesDevice: Bool, body: String) {
        #expect(NoticeText.buildRequest(attempt: "do 3 things", leavesDevice: leavesDevice, deviceNoun: "phone") == body)
    }
}
