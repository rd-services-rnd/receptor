import ReceptorCore

enum ActivityFilter: Hashable, CaseIterable, Identifiable {
    case all
    case worthALook

    var id: Self { self }

    var label: String {
        switch self {
        case .all: "All"
        case .worthALook: "Worth a look"
        }
    }

    func isShown(_ entry: AuditEntry) -> Bool {
        switch self {
        case .all: true
        case .worthALook: entry.outcome != AuditLog.okOutcome
        }
    }
}

enum ActivityWho: Hashable {
    case everyone
    case you
    case agent(String)

    func isShown(_ entry: AuditEntry) -> Bool {
        switch self {
        case .everyone: true
        case .you: ActivityLine.isOwnerActor(entry.actor)
        case .agent(let id): entry.actor == id
        }
    }
}
