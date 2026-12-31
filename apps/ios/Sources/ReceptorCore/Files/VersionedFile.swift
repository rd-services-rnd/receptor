import Foundation

public enum VersionedFileError: Error, Equatable {
    case newerVersion(Int)
    case unknownVersion(Int)
}

public protocol VersionedFileContent: Codable, Sendable, Equatable {
    static var currentVersion: Int { get }
    static var empty: Self { get }
    static func upgrade(_ file: EarlierVersionedFile) throws -> Self?
}

extension VersionedFileContent {
    public static func upgrade(_ file: EarlierVersionedFile) throws -> Self? {
        nil
    }
}

public struct EarlierVersionedFile {
    private struct Stored<Content: Decodable>: Decodable {
        let content: Content
    }

    public let version: Int
    private let data: Data

    init(version: Int, data: Data) {
        self.version = version
        self.data = data
    }

    public func parseContent<Content: Decodable>(as type: Content.Type) throws -> Content {
        try JSONDecoder().decode(Stored<Content>.self, from: data).content
    }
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
            guard let upgraded = try Content.upgrade(EarlierVersionedFile(version: version, data: data)) else {
                throw VersionedFileError.unknownVersion(version)
            }
            return upgraded
        }
        return try JSONDecoder().decode(Envelope<Content>.self, from: data).content
    }

    public static func build<Content: VersionedFileContent>(_ content: Content) throws -> Data {
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.sortedKeys]
        return try encoder.encode(Envelope(version: Content.currentVersion, content: content))
    }
}
