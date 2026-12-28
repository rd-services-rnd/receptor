import ReceptorProtocol
import Testing
@testable import ReceptorCore

struct ContactChangesTests {
    private func prepare(_ store: FakeContactStore, _ argv: String...) throws -> PreparedChange<ChangeResult<ContactCard>> {
        try ContactChanges(store: store).prepare(IosCommandCall.parse(argv: ["contacts"] + argv))
    }

    @Test func addShowsEveryValueThenWritesThem() async throws {
        let store = FakeContactStore()
        let change = try prepare(
            store, "add", "--given", "Sam", "--family", "Lee", "--org", "Acme", "--job", "Plumber",
            "--phone", "mobile:0491 570 006", "--phone", "+61 3 5550 0100", "--email", "Work: sam@example.com"
        )
        #expect(change.preview == ChangePreview(kind: .add, item: "Sam Lee", rows: [
            .fact(label: "First name", value: "Sam"),
            .fact(label: "Last name", value: "Lee"),
            .fact(label: "Company", value: "Acme"),
            .fact(label: "Job title", value: "Plumber"),
            .fact(label: "Phone", value: "mobile: 0491 570 006\n+61 3 5550 0100"),
            .fact(label: "Email", value: "work: sam@example.com"),
        ]))
        #expect(change.preview.band == nil)
        guard case .saved(let card) = try await change.commit() else {
            Issue.record("not saved")
            return
        }
        #expect(card.name == "Sam Lee")
        #expect(card.phones.map(\.value) == ["0491 570 006", "+61 3 5550 0100"])
        #expect(store.state.writes == 1)
    }

    @Test func editShowsOldAndNewForChangedFieldsOnly() async throws {
        let store = FakeContactStore(ChangeFixtures.contact(organisation: "Acme"))
        let change = try prepare(
            store, "edit", "c1", "--given", "Sam", "--family", "Perera", "--org", "",
            "--add-phone", "work:03 5550 0100", "--remove-email", "sam@example.com"
        )
        #expect(change.preview.item == "Sam Lee")
        #expect(change.preview.rows == [
            .fact(label: "Contact", value: "Sam Lee"),
            .change(label: "Last name", before: "Lee", after: "Perera"),
            .change(label: "Company", before: "Acme", after: "None"),
            .change(label: "Phone", before: "mobile: 0491 570 006", after: "mobile: 0491 570 006\nwork: 03 5550 0100"),
            .change(label: "Email", before: "home: sam@example.com", after: "None"),
        ])
        _ = try await change.commit()
        #expect(store.state.item?.familyName == "Perera")
        #expect(store.state.item?.emails.isEmpty == true)
    }

    @Test func aContactChangedWhileAskingIsLeftAlone() async throws {
        let store = FakeContactStore(ChangeFixtures.contact())
        let change = try prepare(store, "edit", "c1", "--family", "Perera")
        store.state.item = ChangeFixtures.contact(family: "Silva")
        await expectRefusal(.failed, "The contact changed while the owner was asked. Nothing was done.") { _ = try await change.commit() }
        #expect(store.state.item?.familyName == "Silva")
        #expect(store.state.writes == 0)
    }

    @Test func aContactRemovedWhileAskingIsNotMadeAgain() async throws {
        let store = FakeContactStore(ChangeFixtures.contact())
        let change = try prepare(store, "edit", "c1", "--family", "Perera")
        store.state.item = nil
        await expectRefusal(.notFound) { _ = try await change.commit() }
        #expect(store.state.writes == 0)
    }

    @Test func aMissingContactIsNotFound() {
        expectRefusal(.notFound, "No contact with id gone.") { _ = try prepare(FakeContactStore(), "edit", "gone", "--given", "Sam") }
    }

    @Test func editsThatMeanNothingOrTooMuchAreRefused() {
        let twice = [LabelledValue(label: "home", value: "111"), LabelledValue(label: "work", value: "111")]
        let store = FakeContactStore(ChangeFixtures.contact(phones: twice))
        expectRefusal(.failed) { _ = try prepare(store, "edit", "c1", "--given", "Sam") }
        expectRefusal(.notFound) { _ = try prepare(store, "edit", "c1", "--remove-phone", "222") }
        expectRefusal(.ambiguous) { _ = try prepare(store, "edit", "c1", "--remove-phone", "111") }
        expectRefusal(.failed) { _ = try prepare(store, "edit", "c1", "--add-email", "sam@example.com") }
        #expect(throws: UsageError("a contact needs a name or a company")) {
            _ = try prepare(store, "edit", "c1", "--given", "", "--family", "")
        }
    }

    @Test(arguments: [
        ["add"], ["add", "--nickname", "Sammy"], ["add", "--given", " "], ["add", "--given", "a\nb"],
        ["add", "--given", "Sam", "--phone", "call me"], ["add", "--given", "Sam", "--phone", "12"],
        ["add", "--given", "Sam", "--phone", "pager:0491570006"], ["add", "--given", "Sam", "--phone", ""],
        ["add", "--given", "Sam", "--email", "sam"], ["add", "--given", "Sam", "--email", "a@b@c"],
        ["add", "--given", "Sam", "--email", "mobile:sam@example.com"],
        ["add", "--given", "Sam", "--phone", "0491570006", "--phone", "0491570006"],
        ["edit", "c1"],
    ])
    func invalidInputIsAUsageError(argv: [String]) {
        #expect(throws: UsageError.self) {
            _ = try ContactChanges(store: FakeContactStore(ChangeFixtures.contact()))
                .prepare(IosCommandCall.parse(argv: ["contacts"] + argv))
        }
    }

    @Test func aContactTakesTwentyNumbersAndNotOneMore() throws {
        let phones = (1...21).flatMap { ["--phone", "049157\(1000 + $0)"] }
        let changes = ContactChanges(store: FakeContactStore())
        _ = try changes.prepare(IosCommandCall.parse(argv: ["contacts", "add", "--given", "Sam"] + phones.dropLast(2)))
        #expect(throws: UsageError.self) {
            _ = try changes.prepare(IosCommandCall.parse(argv: ["contacts", "add", "--given", "Sam"] + phones))
        }
    }
}
