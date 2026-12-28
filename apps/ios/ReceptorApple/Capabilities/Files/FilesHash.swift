import CryptoKit
import Foundation
import ReceptorCore
import ReceptorProtocol

extension FilesProvider {
    static let hashChunkBytes = 1024 * 1024

    func hash(_ call: IosCommandCall, printer: CommandPrinter) -> CommandOutcome {
        var output = ""
        var exitCode = ExitCode.ok
        for path in call.positionals {
            do {
                let sha256 = try readHash(path)
                output += printer.isJson || printer.fields != nil
                    ? printer.render(CommandRecord(["sha256": .string(sha256), "path": .string(path)]))
                    : "\(sha256)  \(path)\n"
            } catch {
                let failure = CapabilityRun.toOutcome(error, command: call.command)
                output += failure.output
                exitCode = failure.exitCode
            }
        }
        return CommandOutcome(output: output, exitCode: exitCode)
    }

    private func readHash(_ path: String) throws -> String {
        let location = try roots.getLocation(path)
        defer { location.endAccess() }
        guard !location.isFolder else {
            throw FileReachText.buildFolder(location.agentPath)
        }
        return try location.read(Self.hashFile)
    }

    static func hashFile(_ url: URL) throws -> String {
        let handle = try FileHandle(forReadingFrom: url)
        var hash = SHA256()
        while let chunk = try handle.read(upToCount: hashChunkBytes), !chunk.isEmpty {
            hash.update(data: chunk)
        }
        try handle.close()
        return hash.finalize().map { String(format: "%02x", $0) }.joined()
    }
}
