import Foundation
import ReceptorCore
import ReceptorProtocol

struct FilesReceiveProvider: CapabilityProvider {
    let files: UploadedFiles
    let maker: FileLinkMaker
    let findAddress: @Sendable () async -> FileLinkAddress?
    let environment: CommandEnvironment

    var commands: Set<IosCommand> {
        [.filesReceive]
    }

    func run(_ call: IosCommandCall, caller: CommandCaller) async -> CommandOutcome {
        await CapabilityRun.run(call, caller: caller, environment: environment) { printer in
            let input = try FilesReceiveInput.parse(call)
            try files.requireFolder(input.folder, connectionId: caller.connectionId)
            let made = try maker.makeUpload(
                input,
                address: await findAddress(),
                connectionId: caller.connectionId,
                ownerName: AppCommandRunner.ownerName,
                clientName: caller.agentName
            )
            return printer.emit(CommandRecord([
                "url": .string(made.url),
                "dir": .string(made.link.folder),
                "expires": .string(FileLink.formatTime(made.link.expiresAtMs)),
                "note": .string(UploadLimit.note),
            ])).about(ActivitySubject(link: .build(made.link)))
        }
    }
}
