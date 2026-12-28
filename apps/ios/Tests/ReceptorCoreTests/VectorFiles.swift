import Foundation

enum VectorFiles {
    static func loadData(_ name: String) throws -> Data {
        let thisFile = URL(fileURLWithPath: #filePath)
        let testsDir = thisFile.deletingLastPathComponent().deletingLastPathComponent()
        let vectorUrl = testsDir.appendingPathComponent("Vectors").appendingPathComponent(name)
        return try Data(contentsOf: vectorUrl)
    }

    static func decode<T: Decodable>(_ type: T.Type, from name: String) throws -> T {
        let data = try loadData(name)
        return try JSONDecoder().decode(T.self, from: data)
    }
}
