import Foundation

enum ProtocolFileError: Error, CustomStringConvertible {
    case missingFile(String)

    var description: String {
        switch self {
        case .missingFile(let path):
            "Missing protocol file at \(path)"
        }
    }
}

enum ProtocolFiles {
    static func getFileURL(_ fileName: String, relativeTo filePath: String = #filePath) throws -> URL {
        let packageRoot = URL(fileURLWithPath: filePath)
            .deletingLastPathComponent()
            .deletingLastPathComponent()
            .deletingLastPathComponent()
        let url = packageRoot
            .appendingPathComponent("../../protocol/\(fileName)")
            .standardizedFileURL
        guard FileManager.default.fileExists(atPath: url.path) else {
            throw ProtocolFileError.missingFile(url.path)
        }
        return url
    }

    static func getData(_ fileName: String, relativeTo filePath: String = #filePath) throws -> Data {
        let url = try getFileURL(fileName, relativeTo: filePath)
        return try Data(contentsOf: url)
    }

    static func decode<T: Decodable>(
        _ type: T.Type,
        from fileName: String,
        relativeTo filePath: String = #filePath
    ) throws -> T {
        let data = try getData(fileName, relativeTo: filePath)
        return try JSONDecoder().decode(type, from: data)
    }
}
