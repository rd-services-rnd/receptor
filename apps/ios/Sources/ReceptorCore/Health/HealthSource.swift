import Foundation

public enum HealthAccess: Sendable, Equatable {
    case notOnDevice
    case notAsked
    case asked
}

public enum HealthSourceFailure: Error, Sendable, Equatable {
    case locked
    case notAsked
    case failed
}

public protocol HealthReading: Sendable {
    func findAccess() async -> HealthAccess
    func askAccess() async -> HealthAccess
    func listRecords(_ type: HealthType, range: HealthRange, limit: Int?) async throws -> [HealthRecord]
    func listDayTotals(_ quantity: HealthQuantity, range: HealthRange, zone: TimeZone) async throws -> [HealthDayTotal]
    func listEarliestShared() async throws -> [HealthType: Int64]
}

public enum HealthSaveState: Sendable, Equatable {
    case saved
    case savedUntilUnlock
}

public protocol HealthEntryStoring: Sendable {
    func canSave(_ entry: HealthEntry) -> Bool
    func listOwnEntries(_ type: HealthType, keys: Set<String>) async throws -> [HealthStoredEntry]
    func listOwnEntries(_ type: HealthType, range: HealthRange) async throws -> [HealthStoredEntry]
    func save(_ entries: [HealthStoredEntry], version: Int64) async throws -> HealthSaveState
    func removeOlder(_ type: HealthType, keys: Set<String>, version: Int64) async -> Bool
    func delete(_ type: HealthType, keys: Set<String>) async throws
}

public protocol HealthOwnerStoring: Sendable {
    func find() throws -> HealthOwners
    func update(_ change: (HealthOwners) throws -> HealthOwners) throws
}

public enum HealthAccessCheck {
    public static func requireAsked(_ source: any HealthReading, ownerName: String) async throws {
        var access = await source.findAccess()
        if access == .notAsked {
            access = await source.askAccess()
        }
        switch access {
        case .asked: return
        case .notAsked: throw buildFailure(.notAsked, ownerName: ownerName)
        case .notOnDevice: throw Reasons.fail(.unavailable, "This device has no Apple Health.")
        }
    }

    public static func toFailure(_ error: any Error, ownerName: String) -> any Error {
        guard let failure = error as? HealthSourceFailure else {
            return error
        }
        return buildFailure(failure, ownerName: ownerName)
    }

    private static func buildFailure(_ failure: HealthSourceFailure, ownerName: String) -> CommandFailure {
        switch failure {
        case .locked:
            Reasons.fail(
                .locked,
                "The phone is locked, so iOS keeps Apple Health closed. This doesn't mean there is no data.",
                hint: "Try again once the phone is unlocked."
            )
        case .notAsked:
            Reasons.fail(
                .unavailable,
                "iOS hasn't asked \(ownerName) about Apple Health yet.",
                hint: "\(ownerName) needs to open Receptor on the phone so iOS can ask."
            )
        case .failed:
            Reasons.fail(.failed, "Apple Health couldn't finish that. This doesn't mean there is no data.")
        }
    }
}
