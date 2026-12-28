import Foundation
import ReceptorCore
import ReceptorProtocol
import Testing
@testable import Receptor

struct FakeContactsSource: ContactsSource {
    let access: FakeAccess
    let cards: [ContactCard]

    func findAccess() -> IosAccess { access.find() }
    func askAccess() async -> IosAccess { access.ask() }

    func search(_ search: ContactSearch, limit: Int) throws -> [ContactCard] {
        let found = switch search {
        case .everyone: cards
        case .byName(let name): cards.filter { $0.name.contains(name) }
        case .byPhone, .byEmail: [ContactCard]()
        }
        return Array(found.prefix(limit))
    }
}

struct ContactsProviderTests {
    static let sam = ContactCard(
        id: "A1",
        name: "Sam Lee",
        givenName: "Sam",
        familyName: "Lee",
        nickname: "",
        organisation: "Acme",
        jobTitle: "",
        phones: [LabelledValue(label: "mobile", value: "+61 400 000 000")],
        emails: [],
        addresses: [],
        birthday: "--04-02"
    )

    private func build(_ access: FakeAccess) -> ContactsProvider {
        ContactsProvider(source: FakeContactsSource(access: access, cards: [Self.sam]), environment: CapabilityFixture.buildEnvironment())
    }

    @Test func searchPrintsIdsNamesAndNumbers() async throws {
        let outcome = try await CapabilityFixture.run(build(FakeAccess(.granted)), "contacts search Sam --json")

        #expect(outcome == .ok("{\"id\":\"A1\",\"name\":\"Sam Lee\",\"phones\":[\"+61 400 000 000\"]}\n"))
    }

    @Test func searchWithoutATextListsEveryoneAndSaysWhenThereAreMore() async throws {
        let cards = ["Ann", "Ben", "Cat"].map { ContactsProviderTests.sam.renamed($0) }
        let provider = ContactsProvider(
            source: FakeContactsSource(access: FakeAccess(.granted), cards: cards),
            environment: CapabilityFixture.buildEnvironment()
        )

        let all = try await CapabilityFixture.run(provider, "contacts search --fields name")
        let some = try await CapabilityFixture.run(provider, "contacts search --fields name --limit 2")

        #expect(all == .ok("name\nAnn\nBen\nCat\n"))
        #expect(some == .ok("name\nAnn\nBen\nNote: there are more. Use --limit for more than 2.\n"))
    }

    @Test func getPrintsTheWholeCardWithLabels() async throws {
        let outcome = try await CapabilityFixture.run(build(FakeAccess(.granted)), "contacts get A1")

        #expect(outcome == .ok("id: A1\nname: Sam Lee\ngiven: Sam\nfamily: Lee\norg: Acme\nphones: mobile: +61 400 000 000\nbirthday: --04-02\n"))
    }

    @Test func getOfAnUnknownIdIsNotFound() async throws {
        let outcome = try await CapabilityFixture.run(build(FakeAccess(.granted)), "contacts get Z9")

        #expect(outcome.exitCode == .failed)
        #expect(outcome.output.hasPrefix("receptor: not-found: No contact with id Z9."))
    }

    @Test func limitedAccessSaysSoWhenNothingMatches() async throws {
        let outcome = try await CapabilityFixture.run(build(FakeAccess(.limited)), "contacts search Kim")

        #expect(outcome == .ok("(none among the contacts the owner shared with Receptor)\n"))
    }

    @Test func deniedAccessIsUnavailableAndNeverAnEmptyList() async throws {
        let access = FakeAccess(.denied)
        let outcome = try await CapabilityFixture.run(build(access), "contacts search Sam")

        #expect(outcome.exitCode == .unavailable)
        #expect(outcome.output.hasPrefix("receptor: unavailable: iOS hasn't given Receptor access to Contacts."))
        #expect(access.askCount == 0)
    }

    @Test func iosIsAskedOnlyWhenItHasNotBeenAsked() async throws {
        let access = FakeAccess(.notAsked, afterAsk: .granted)
        let outcome = try await CapabilityFixture.run(build(access), "contacts search Sam")

        #expect(outcome.exitCode == .ok)
        #expect(access.askCount == 1)
    }

    @Test func anUnansweredAskSaysIosHasNotAsked() async throws {
        let outcome = try await CapabilityFixture.run(build(FakeAccess(.notAsked)), "contacts search Sam")

        #expect(outcome.exitCode == .unavailable)
        #expect(outcome.output.hasPrefix("receptor: unavailable: iOS hasn't asked about Contacts yet."))
    }
}

extension ContactCard {
    func renamed(_ name: String) -> ContactCard {
        ContactCard(
            id: name, name: name, givenName: name, familyName: "", nickname: "", organisation: "", jobTitle: "",
            phones: [], emails: [], addresses: [], birthday: nil
        )
    }
}
