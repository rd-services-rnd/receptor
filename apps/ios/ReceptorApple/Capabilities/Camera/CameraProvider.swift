import CryptoKit
import Foundation
import ReceptorCore

struct CameraProvider: PreparingProvider {
    static let maxPx = 1600
    static let fileExtension = "jpg"

    let source: any CameraSource
    let stage: CameraPreview
    let readOwnerState: @Sendable () -> OwnerState
    let ids: Ids
    let environment: CommandEnvironment
    let commands: Set<IosCommand> = [.camPhoto]

    func prepare(_ call: IosCommandCall, caller: CommandCaller) async -> PreparedCommand {
        var ready: PreparedCommand?
        let outcome = await CapabilityRun.run(call, caller: caller, environment: environment) { printer in
            let lens = try CameraLens.parse(call)
            if let path = printer.outPath {
                try printer.files.requireWritable(path)
            }
            if let failure = await IosAccessCheck.requireRead(.camera, source: source) {
                throw failure
            }
            guard source.hasLens(lens) else {
                throw CameraStop.unavailable.buildFailure()
            }
            ready = .ready(.photo(lens)) {
                await take(lens, call: call, caller: caller, printer: printer)
            }
            return .ok("")
        }
        return ready ?? .refused(outcome)
    }

    private func take(_ lens: CameraLens, call: IosCommandCall, caller: CommandCaller, printer: CommandPrinter) async -> CommandOutcome {
        await CapabilityRun.run(call, caller: caller, environment: environment) { _ in
            guard let ticket = caller.cameraTicket, ticket.connectionId == caller.connectionId else {
                throw CameraStop.cancelled.buildFailure()
            }
            let turn = CameraTurn(preview: stage, ticket: ticket)
            let shot = CameraShot(id: ids.short(), agentName: caller.agentName, lens: lens)
            let taken = try await shot.take(on: turn, deadline: caller.deadline, clock: environment.clock) {
                findRefusal(call, caller: caller)
            }
            let photo = try ImageRender.render(taken, crop: nil, maxPx: Self.maxPx, forceJpeg: true)
            if let failure = findRefusal(call, caller: caller) {
                throw failure
            }
            guard await stage.allows(ticket), !caller.deadline.isOver(nowMs: environment.clock.nowMs()) else {
                throw CameraStop.cancelled.buildFailure()
            }
            let staged = try printer.files.stagePhoto(photo.data, to: printer.outPath ?? "cam-\(shot.id).\(Self.fileExtension)")
            let saved = CameraSession.Photo(sizeBytes: photo.data.count, digest: Data(SHA256.hash(data: photo.data)))
            let path = staged.path
            guard try await stage.commit(staged, ticket: ticket, photo: saved, deadline: caller.deadline, clock: environment.clock) else {
                throw CameraStop.cancelled.buildFailure()
            }
            let item = ActivityItem.file(path: path, version: FileVersion(sizeBytes: Int64(photo.data.count), modifiedMs: nil))
            guard printer.isJson || printer.fields != nil else {
                return CommandOutcome.ok(path + "\n").about(item)
            }
            return printer.emit(CommandRecord([
                "path": .string(path),
                "lens": .string(lens.key),
                "width": .count(photo.width),
                "height": .count(photo.height),
            ])).about(item)
        }
    }

    private func findRefusal(_ call: IosCommandCall, caller: CommandCaller) -> CommandFailure? {
        guard case .refuse(let refusal) = readOwnerState().decide(call: call, connectionId: caller.connectionId) else {
            return nil
        }
        return refusal.buildFailure(ownerName: AppCommandRunner.ownerName, clientName: caller.agentName)
    }
}
