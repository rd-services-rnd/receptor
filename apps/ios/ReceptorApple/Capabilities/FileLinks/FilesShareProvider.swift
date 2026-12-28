import Foundation
import ReceptorCore
import ReceptorProtocol

struct FilesShareProvider: PreparingProvider {
    let files: LinkedFiles
    let links: FileLinks
    let maker: FileLinkMaker
    let findAddress: @Sendable () async -> FileLinkAddress?
    let environment: CommandEnvironment

    var commands: Set<IosCommand> {
        [.filesShare]
    }

    func prepare(_ call: IosCommandCall, caller: CommandCaller) async -> PreparedCommand {
        var ready: PreparedCommand?
        let outcome = await CapabilityRun.run(call, caller: caller, environment: environment) { printer in
            let input = try FilesShareInput.parse(call)
            try maker.requireReachable(
                input,
                address: await findAddress(),
                connectionId: caller.connectionId,
                ownerName: AppCommandRunner.ownerName
            )
            files.originals.removeCopies(keeping: links.listLive())
            let prepared = try await files.prepare(input, connectionId: caller.connectionId)
            ready = .ready(.send(prepared.send)) {
                await share(prepared.file, input: input, call: call, caller: caller, printer: printer)
            }
            return .ok("")
        }
        return ready ?? .refused(outcome)
    }

    private func share(
        _ file: ShareableFile,
        input: FilesShareInput,
        call: IosCommandCall,
        caller: CommandCaller,
        printer: CommandPrinter
    ) async -> CommandOutcome {
        await CapabilityRun.run(call, caller: caller, environment: environment) { _ in
            let made = try await maker.make(
                input,
                file: file,
                address: await findAddress(),
                connectionId: caller.connectionId,
                ownerName: AppCommandRunner.ownerName,
                clientName: caller.agentName
            )
            return printer.emit(Self.buildRecord(made)).about(.build(made.link, device: made.device))
        }
    }

    static func buildRecord(_ made: FileLinkMade) -> CommandRecord {
        let link = made.link
        let isTooBig = SendEstimate.isTooBigForOneWake(sizeBytes: link.version.sizeBytes)
        return CommandRecord([
            "url": .string(made.url),
            "device": made.device.map { .string($0.value) },
            "path": .string(link.path),
            "expires": .string(FileLink.formatTime(link.expiresAtMs)),
            "once": .bool(link.isOnce),
            "note": isTooBig ? .string(SendEstimate.keepOpenNote) : nil,
        ])
    }
}
