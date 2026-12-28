import Foundation
import ReceptorCore
import ReceptorProtocol

struct FilesLinksProvider: CapabilityProvider {
    let links: FileLinks
    let environment: CommandEnvironment

    var commands: Set<IosCommand> {
        [.filesLinks, .filesRevoke]
    }

    func run(_ call: IosCommandCall, caller: CommandCaller) async -> CommandOutcome {
        await CapabilityRun.run(call, caller: caller, environment: environment) { printer in
            switch call.command {
            case .filesRevoke:
                return try revoke(call, caller: caller)
            default:
                let live = links.listLive(connectionId: caller.connectionId)
                let uploads = links.listLiveUploads(connectionId: caller.connectionId)
                return try printer.emitList(
                    live.map(Self.buildRecord) + uploads.map(Self.buildUploadRecord),
                    environment: environment
                )
            }
        }
    }

    private func revoke(_ call: IosCommandCall, caller: CommandCaller) throws -> CommandOutcome {
        let target = try FilesRevokeInput.parse(call)
        let count = try links.revoke(target, connectionId: caller.connectionId, by: .agent)
        return CommandOutcome(
            output: FilesRevokeInput.buildSummary(count: count) + "\n",
            exitCode: count > 0 || target == .all ? .ok : .failed
        )
    }

    static func buildRecord(_ link: FileLink) -> CommandRecord {
        CommandRecord([
            "id": .string(link.id),
            "kind": .string(FileLink.shareKind),
            "path": .string(link.path),
            "expires": .string(FileLink.formatTime(link.expiresAtMs)),
            "once": .bool(link.isOnce),
        ])
    }

    static func buildUploadRecord(_ link: UploadLink) -> CommandRecord {
        CommandRecord([
            "id": .string(link.id),
            "kind": .string(UploadLink.uploadKind),
            "path": .string(link.folder),
            "expires": .string(FileLink.formatTime(link.expiresAtMs)),
            "once": .bool(true),
        ])
    }
}
