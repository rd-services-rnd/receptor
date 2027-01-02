import Foundation
import ReceptorCore

protocol OutputFiles: Sendable {
    func requireWritable(_ path: String) throws
    func write(_ data: Data, to path: String) throws -> String
    func stagePhoto(_ data: Data, to path: String) throws -> StagedPhoto
    func writeHealth(_ data: Data, named name: String) throws -> String
    func copy(_ source: URL, to path: String) throws -> String
    func scoped(to connectionId: String) throws -> any OutputFiles
}

enum OutputFileName {
    static func build(command: IosCommand, detail: String? = nil, nowMs: Int64, fileExtension: String) -> String {
        let name = command.words + [detail, String(nowMs / 1000)].compactMap { $0 }
        return "\(name.joined(separator: "-")).\(fileExtension)"
    }
}
