import Foundation

public struct LabelledValue: Sendable, Equatable {
    public let label: String
    public let value: String

    public init(label: String, value: String) {
        self.label = label
        self.value = value
    }

    public func toText() -> String {
        label.isEmpty ? value : "\(label): \(value)"
    }
}

public struct ContactCard: Sendable, Equatable {
    public let id: String
    public let name: String
    public let givenName: String
    public let familyName: String
    public let nickname: String
    public let organisation: String
    public let jobTitle: String
    public let phones: [LabelledValue]
    public let emails: [LabelledValue]
    public let addresses: [LabelledValue]
    public let birthday: String?

    public init(
        id: String,
        name: String,
        givenName: String,
        familyName: String,
        nickname: String,
        organisation: String,
        jobTitle: String,
        phones: [LabelledValue],
        emails: [LabelledValue],
        addresses: [LabelledValue],
        birthday: String?
    ) {
        self.id = id
        self.name = name
        self.givenName = givenName
        self.familyName = familyName
        self.nickname = nickname
        self.organisation = organisation
        self.jobTitle = jobTitle
        self.phones = phones
        self.emails = emails
        self.addresses = addresses
        self.birthday = birthday
    }
}

public struct LinkedContact: Sendable, Equatable {
    public let contact: ContactCard
    public let cardIds: Set<String>

    public init(contact: ContactCard, cardIds: Set<String>) {
        self.contact = contact
        self.cardIds = cardIds
    }
}

public struct ContactNames: Sendable, Equatable {
    public let given: Edited<String>
    public let family: Edited<String>
    public let nickname: Edited<String>
    public let organisation: Edited<String>
    public let job: Edited<String>

    static let kept = ContactNames(given: .kept, family: .kept, nickname: .kept, organisation: .kept, job: .kept)
}

public struct ContactEntries: Sendable, Equatable {
    public let removed: [String]
    public let added: [ContactEntry]

    static let kept = ContactEntries(removed: [], added: [])

    func apply(to current: [LabelledValue]) -> [LabelledValue] {
        current.filter { !removed.contains($0.value) }
            + added.map { LabelledValue(label: $0.label?.rawValue ?? "", value: $0.value) }
    }
}

public struct ContactEdits: Sendable, Equatable {
    public let names: ContactNames
    public let phones: ContactEntries
    public let emails: ContactEntries
}

public protocol ContactStoring: Sendable {
    func findContact(id: String) throws -> ContactCard?
    func addContact(_ edits: ContactEdits) throws -> ContactCard
    func editContact(id: String, _ edits: ContactEdits, check: (ContactCard) throws -> Void) throws -> ContactCard?
    func findLinkedContact(id: String) throws -> LinkedContact?
    func deleteContact(id: String, check: (LinkedContact) throws -> Void) throws -> Bool
}
