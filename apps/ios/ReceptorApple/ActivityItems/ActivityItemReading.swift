import Foundation
import ReceptorCore

enum ActivityItemOpening: Sendable, Equatable {
    case file(path: String)
    case photo(id: String)
    case contact(id: String)
    case event(EventTarget)
}

struct ActivityItemFacts: Sendable, Equatable {
    let symbolName: String
    let title: String
    let detail: String
    var note: String?
    var picture: Data?
    let opening: ActivityItemOpening
}

enum ActivityItemReading: Sendable, Equatable {
    case openable(ActivityItemFacts)
    case facts([ChangeRow])
    case downloading
    case missing(name: String?)
    case unreadable(name: String?)
    case accessOff(IosAbility)
    case notChosen(IosAbility)

    var isSharedVersionGone: Bool {
        switch self {
        case .missing: true
        case .openable(let facts): facts.note != nil
        case .facts, .downloading, .unreadable, .accessOff, .notChosen: false
        }
    }
}

struct ActivityPreview: Sendable {
    let url: URL
    let access: ScopedAccess?
}
