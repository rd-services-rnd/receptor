import Foundation

public enum VersionedFileError: Error, Equatable {
    case newerVersion(Int)
    case unknownVersion(Int)
}

public protocol VersionedFileContent: Codable, Sendable, Equatable {
    static var currentVersion: Int { get }
    static var empty: Self { get }
}

public enum VersionedFile {
    private struct VersionProbe: Decodable {
        let version: Int
    }

    private struct Envelope<Content: VersionedFileContent>: Codable {
        let version: Int
        let content: Content
    }

    public static func parse<Content: VersionedFileContent>(_ data: Data, as type: Content.Type) throws -> Content {
        let version = try JSONDecoder().decode(VersionProbe.self, from: data).version
        guard version <= Content.currentVersion else {
            throw VersionedFileError.newerVersion(version)
        }
        guard version == Content.currentVersion else {
            throw VersionedFileError.unknownVersion(version)
        }
        return try JSONDecoder().decode(Envelope<Content>.self, from: data).content
    }

    public static func build<Content: VersionedFileContent>(_ content: Content) throws -> Data {
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.sortedKeys]
        return try encoder.encode(Envelope(version: Content.currentVersion, content: content))
    }
}
