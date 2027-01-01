import Foundation

public enum OwnerFileError: Error, Equatable {
    case otherVersion(Int?)
}

public enum OwnerFile {
    typealias UpgradeStep = @Sendable (Data) throws -> Data

    static let oldestVersion = 5
    public static let currentVersion = 6
    static let upgradeSteps: [UpgradeStep] = [{ data in
        let previous = try JSONDecoder().decode(Envelope.self, from: data)
        return try JSONEncoder().encode(Envelope(version: 6, state: previous.state))
    }]

    private struct VersionProbe: Decodable {
        let version: Int?
    }

    private struct Envelope: Codable {
        let version: Int
        let state: OwnerState
    }

    public static func findVersion(_ data: Data) throws -> Int? {
        try JSONDecoder().decode(VersionProbe.self, from: data).version
    }

    public static func parse(_ data: Data) throws -> OwnerState {
        let version = try findVersion(data)
        guard let version, (oldestVersion...currentVersion).contains(version) else {
            throw OwnerFileError.otherVersion(version)
        }
        let upgraded = try upgrade(data, from: version, through: upgradeSteps)
        return try JSONDecoder().decode(Envelope.self, from: upgraded).state
    }

    public static func build(_ state: OwnerState) throws -> Data {
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.sortedKeys]
        return try encoder.encode(Envelope(version: currentVersion, state: state))
    }

    static func upgrade(_ data: Data, from version: Int, through steps: [UpgradeStep]) throws -> Data {
        try steps.dropFirst(version - oldestVersion).reduce(data) { upgraded, step in try step(upgraded) }
    }
}
