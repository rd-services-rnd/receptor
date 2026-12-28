import Contacts
import Foundation
import ReceptorCore

final class SystemContactsSource: ContactsSource, @unchecked Sendable {
    nonisolated(unsafe) private static let summaryKeys: [CNKeyDescriptor] = [
        CNContactFormatter.descriptorForRequiredKeys(for: .fullName),
        CNContactPhoneNumbersKey as CNKeyDescriptor,
        CNContactEmailAddressesKey as CNKeyDescriptor,
    ]
    nonisolated(unsafe) private static let fullKeys: [CNKeyDescriptor] = summaryKeys + [
        CNContactGivenNameKey as CNKeyDescriptor,
        CNContactFamilyNameKey as CNKeyDescriptor,
        CNContactNicknameKey as CNKeyDescriptor,
        CNContactOrganizationNameKey as CNKeyDescriptor,
        CNContactJobTitleKey as CNKeyDescriptor,
        CNContactPostalAddressesKey as CNKeyDescriptor,
        CNContactBirthdayKey as CNKeyDescriptor,
    ]

    private let store = CNContactStore()

    func findAccess() -> IosAccess {
        switch CNContactStore.authorizationStatus(for: .contacts) {
        case .notDetermined: .notAsked
        case .restricted: .restricted
        case .denied: .denied
        case .limited: .limited
        case .authorized: .granted
        @unknown default: .denied
        }
    }

    func askAccess() async -> IosAccess {
        do {
            _ = try await store.requestAccess(for: .contacts)
        } catch {
            AppLog.record(.iosAccessAskFailed)
        }
        return findAccess()
    }

    func search(_ search: ContactSearch, limit: Int) throws -> [ContactCard] {
        let request = CNContactFetchRequest(keysToFetch: Self.fullKeys)
        request.sortOrder = .userDefault
        request.predicate = switch search {
        case .everyone: nil
        case .byEmail(let address): CNContact.predicateForContacts(matchingEmailAddress: address)
        case .byPhone(let number): CNContact.predicateForContacts(matching: CNPhoneNumber(stringValue: number))
        case .byName(let name): CNContact.predicateForContacts(matchingName: name)
        }
        var cards: [ContactCard] = []
        try store.enumerateContacts(with: request) { contact, stop in
            cards.append(Self.toCard(contact))
            stop.pointee = ObjCBool(cards.count >= limit)
        }
        return cards
    }

    func findContact(id: String) throws -> ContactCard? {
        try findStored(id: id).map(Self.toCard)
    }

    func addContact(_ edits: ContactEdits) throws -> ContactCard {
        let contact = CNMutableContact()
        Self.apply(edits, to: contact)
        let request = CNSaveRequest()
        request.add(contact, toContainerWithIdentifier: nil)
        try store.execute(request)
        return try findContact(id: contact.identifier) ?? Self.toCard(contact)
    }

    func editContact(
        id: String,
        _ edits: ContactEdits,
        check: (ContactCard) throws -> Void
    ) throws -> ContactCard? {
        guard let stored = try findStored(id: id), let contact = stored.mutableCopy() as? CNMutableContact else {
            return nil
        }
        try check(Self.toCard(stored))
        Self.apply(edits, to: contact)
        let request = CNSaveRequest()
        request.update(contact)
        try store.execute(request)
        return try findContact(id: id) ?? Self.toCard(contact)
    }

    func findLinkedContact(id: String) throws -> LinkedContact? {
        guard let stored = try findStored(id: id) else {
            return nil
        }
        let cards = try listLinkedCards(of: stored)
        return LinkedContact(contact: Self.toCard(stored), cardIds: Set(cards.map(\.identifier)))
    }

    func deleteContact(id: String, check: (LinkedContact) throws -> Void) throws -> Bool {
        guard let stored = try findStored(id: id) else {
            return false
        }
        let cards = try listLinkedCards(of: stored)
        let cardIds = Set(cards.map(\.identifier))
        try check(LinkedContact(contact: Self.toCard(stored), cardIds: cardIds))
        let request = CNSaveRequest()
        for case let card as CNMutableContact in cards.map({ $0.mutableCopy() }) {
            request.delete(card)
        }
        try store.execute(request)
        let left = try listCards { cardIds.contains($0.identifier) }
        guard left.isEmpty else {
            throw Reasons.fail(.failed, "iOS kept part of the contact. Check it in Contacts.")
        }
        return true
    }

    private func listLinkedCards(of contact: CNContact) throws -> [CNContact] {
        try listCards {
            $0.identifier == contact.identifier || contact.isUnifiedWithContact(withIdentifier: $0.identifier)
        }
    }

    private func listCards(where isIncluded: (CNContact) -> Bool) throws -> [CNContact] {
        let request = CNContactFetchRequest(keysToFetch: [CNContactIdentifierKey as CNKeyDescriptor])
        request.unifyResults = false
        var cards: [CNContact] = []
        try store.enumerateContacts(with: request) { card, _ in
            if isIncluded(card) {
                cards.append(card)
            }
        }
        return cards
    }

    private func findStored(id: String) throws -> CNContact? {
        let predicate = CNContact.predicateForContacts(withIdentifiers: [id])
        return try store.unifiedContacts(matching: predicate, keysToFetch: Self.fullKeys).first
    }

    private static func apply(_ edits: ContactEdits, to contact: CNMutableContact) {
        contact.givenName = edits.names.given.apply(to: contact.givenName)
        contact.familyName = edits.names.family.apply(to: contact.familyName)
        contact.nickname = edits.names.nickname.apply(to: contact.nickname)
        contact.organizationName = edits.names.organisation.apply(to: contact.organizationName)
        contact.jobTitle = edits.names.job.apply(to: contact.jobTitle)
        contact.phoneNumbers = contact.phoneNumbers.filter { !edits.phones.removed.contains($0.value.stringValue) }
            + edits.phones.added.map {
                CNLabeledValue(label: $0.label.map(toStoredLabel), value: CNPhoneNumber(stringValue: $0.value))
            }
        contact.emailAddresses = contact.emailAddresses.filter { !edits.emails.removed.contains($0.value as String) }
            + edits.emails.added.map {
                CNLabeledValue(label: $0.label.map(toStoredLabel), value: $0.value as NSString)
            }
    }

    private static func toStoredLabel(_ label: ContactLabel) -> String {
        switch label {
        case .mobile: CNLabelPhoneNumberMobile
        case .home: CNLabelHome
        case .work: CNLabelWork
        case .main: CNLabelPhoneNumberMain
        case .school: CNLabelSchool
        case .other: CNLabelOther
        }
    }

    private static func toCard(_ contact: CNContact) -> ContactCard {
        ContactCard(
            id: contact.identifier,
            name: CNContactFormatter.string(from: contact, style: .fullName) ?? "",
            givenName: contact.givenName,
            familyName: contact.familyName,
            nickname: contact.nickname,
            organisation: contact.organizationName,
            jobTitle: contact.jobTitle,
            phones: contact.phoneNumbers.map { LabelledValue(label: toLabel($0.label), value: $0.value.stringValue) },
            emails: contact.emailAddresses.map { LabelledValue(label: toLabel($0.label), value: $0.value as String) },
            addresses: contact.postalAddresses.map {
                let text = CNPostalAddressFormatter.string(from: $0.value, style: .mailingAddress)
                return LabelledValue(label: toLabel($0.label), value: text.replacingOccurrences(of: "\n", with: ", "))
            },
            birthday: contact.birthday.flatMap(toBirthday)
        )
    }

    private static func toLabel(_ label: String?) -> String {
        label.map { CNLabeledValue<NSString>.localizedString(forLabel: $0) } ?? ""
    }

    private static func toBirthday(_ parts: DateComponents) -> String? {
        guard let month = parts.month, let day = parts.day else {
            return nil
        }
        let monthDay = String(format: "%02d-%02d", month, day)
        return parts.year.map { String(format: "%04d-", $0) + monthDay } ?? "--" + monthDay
    }
}
