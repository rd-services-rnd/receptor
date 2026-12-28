import ReceptorProtocol
import Testing
@testable import ReceptorCore

struct ContactDeleteTests {
    private let store = FakeContactStore(ContactCard(
        id: "c1",
        name: "Sam Lee",
        givenName: "Sam",
        familyName: "Lee",
        nickname: "Sammy",
        organisation: "Acme",
        jobTitle: "Plumber",
        phones: [LabelledValue(label: "mobile", value: "0491 570 006"), LabelledValue(label: "work", value: "03 5550 0100")],
        emails: [LabelledValue(label: "home", value: "sam@example.com")],
        addresses: [LabelledValue(label: "home", value: "1 Example Street, Sydney")],
        birthday: "1990-02-03"
    ))

    private func prepare(_ id: String = "c1") throws -> PreparedChange<ChangeResult<ContactCard>> {
        try ContactChanges(store: store).prepare(IosCommandCall.parse(argv: ["contacts", "delete", id]))
    }

    @Test func theRequestListsEverythingItCanReadThenDeletes() async throws {
        let change = try prepare()
        #expect(change.preview == ChangePreview(
            kind: .delete,
            item: "Sam Lee",
            rows: [
                .fact(label: "Contact", value: "Sam Lee"),
                .fact(label: "Nickname", value: "Sammy"),
                .fact(label: "Company", value: "Acme"),
                .fact(label: "Job title", value: "Plumber"),
                .fact(label: "Phone", value: "mobile: 0491 570 006\nwork: 03 5550 0100"),
                .fact(label: "Email", value: "home: sam@example.com"),
                .fact(label: "Address", value: "home: 1 Example Street, Sydney"),
                .fact(label: "Birthday", value: "1990-02-03"),
            ],
            warning: "Deletes the whole contact, with anything not shown here, such as a photo or notes."
        ))
        #expect(change.preview.band == "Can’t be undone")
        #expect(store.state.writes == 0)
        #expect(try await change.commit() == .deleted(id: "c1"))
        #expect(store.state.item == nil)
        #expect(store.state.writes == 1)
    }

    @Test func aContactJoinedFromSeveralAccountsSaysHowManyCardsGo() throws {
        store.linkedIds.item = ["c2", "c3"]
        #expect(try prepare().preview.warning == "Deletes 3 linked cards, with anything not shown here, such as a photo or notes.")
    }

    @Test func aDeleteChangesEveryLinkedCard() throws {
        store.linkedIds.item = ["c2", "c3"]
        #expect(try prepare().items == Set(["c1", "c2", "c3"].map { ChangedItem(noun: "contact", id: $0) }))
    }

    @Test func aContactWithNoNameIsShownByItsCompany() throws {
        store.state.item = ChangeFixtures.contact(given: "", family: "", organisation: "Acme")
        #expect(try prepare().preview.item == "Acme")
    }

    @Test func aContactChangedWhileAskingIsKept() async throws {
        let change = try prepare()
        store.state.item = ChangeFixtures.contact(family: "Silva")
        await expectRefusal(.failed, "The contact changed while the owner was asked. Nothing was done.") { _ = try await change.commit() }
        #expect(store.state.writes == 0)
    }

    @Test func aCardLinkedWhileAskingKeepsEveryCard() async throws {
        let change = try prepare()
        store.linkedIds.item = ["c2"]
        await expectRefusal(.failed, "The contact changed while the owner was asked. Nothing was done.") { _ = try await change.commit() }
        #expect(store.state.writes == 0)
    }

    @Test func aContactAlreadyGoneIsNotFound() async throws {
        let change = try prepare()
        store.state.item = nil
        await expectRefusal(.notFound, "The contact is no longer there. Nothing was done.") { _ = try await change.commit() }
        expectRefusal(.notFound, "No contact with id gone.") { _ = try prepare("gone") }
    }
}
