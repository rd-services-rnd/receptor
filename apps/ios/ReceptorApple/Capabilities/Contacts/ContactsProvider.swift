import Foundation
import ReceptorCore
import ReceptorProtocol

struct ContactsProvider: CapabilityProvider {
    static let limitedEmptyText = "(none among the contacts \(AppCommandRunner.ownerName) shared with Receptor)"

    let source: any ContactsSource
    let environment: CommandEnvironment

    var commands: Set<IosCommand> {
        [.contactsSearch, .contactsGet]
    }

    func run(_ call: IosCommandCall, caller: CommandCaller) async -> CommandOutcome {
        await CapabilityRun.run(call, caller: caller, environment: environment, access: (.contacts, source)) { printer in
            switch call.command {
            case .contactsGet:
                let id = call.positionals[0]
                guard let card = try source.findContact(id: id) else {
                    throw Reasons.fail(.notFound, "No contact with id \(id).", hint: "Find ids with receptor contacts search.")
                }
                return printer.emit(Self.buildFull(card))
            default:
                let cards = try source.search(ContactSearch.parse(call.positionals), limit: printer.limit + 1)
                let empty = source.findAccess() == .limited ? Self.limitedEmptyText : CommandPrinter.noneText
                let note = cards.count > printer.limit ? ListLimit.buildMoreNote(shown: printer.limit) : nil
                return try printer.emitList(cards.map(Self.buildSummary), empty: empty, note: note, environment: environment)
            }
        }
    }

    static func buildSummary(_ card: ContactCard) -> CommandRecord {
        CommandRecord([
            "id": .string(card.id),
            "name": .string(card.name),
            "phones": .texts(card.phones.map(\.value)),
            "emails": .texts(card.emails.map(\.value)),
        ])
    }

    static func buildFull(_ card: ContactCard) -> CommandRecord {
        CommandRecord([
            "id": .string(card.id),
            "name": .string(card.name),
            "given": .text(card.givenName),
            "family": .text(card.familyName),
            "nickname": .text(card.nickname),
            "org": .text(card.organisation),
            "job": .text(card.jobTitle),
            "phones": .texts(card.phones.map { $0.toText() }),
            "emails": .texts(card.emails.map { $0.toText() }),
            "addresses": .texts(card.addresses.map { $0.toText() }),
            "birthday": .text(card.birthday),
        ])
    }
}
