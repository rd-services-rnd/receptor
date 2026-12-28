import Foundation
import Photos
import ReceptorCore
import ReceptorProtocol
import Synchronization

struct PhotosSaveProvider: PreparingProvider {
    let environment: CommandEnvironment
    var askPermission: @Sendable () async -> PHAuthorizationStatus = { await PHPhotoLibrary.requestAuthorization(for: .addOnly) }
    let commands: Set<IosCommand> = [.photosSave]

    func prepare(_ call: IosCommandCall, caller: CommandCaller) async -> PreparedCommand {
        var ready: PreparedCommand?
        let outcome = await CapabilityRun.run(call, caller: caller, environment: environment) { printer in
            guard let roots = printer.files as? AppFileRoots else {
                throw Reasons.fail(.unavailable, "Workspace unavailable.")
            }
            let media = try await WorkspaceMedia.read(call.positionals[0], roots: roots)
            let shown = AskedMedia(name: media.name, sizeBytes: Int64(media.sizeBytes), picture: media.picture)
            ready = .ready(.save(shown)) {
                await save(media, call: call, caller: caller)
            }
            return .ok("")
        }
        return ready ?? .refused(outcome)
    }

    private func save(_ media: WorkspaceMedia, call: IosCommandCall, caller: CommandCaller) async -> CommandOutcome {
        await CapabilityRun.run(call, caller: caller, environment: environment) { printer in
            let id = try await save(media, by: caller.deadline)
            return printer.emit(CommandRecord([
                "uri": .string(id),
                "name": .string(media.name),
                "mimeType": .string(media.mimeType),
                "sizeBytes": .count(media.sizeBytes),
            ])).about(.photo(id: id, copyPath: call.positionals[0]))
        }
    }

    private func save(_ media: WorkspaceMedia, by deadline: CallDeadline) async throws -> String {
        guard let permission = await deadline.findInTime(clock: environment.clock, work: askPermission) else {
            throw CallDeadline.buildOver()
        }
        guard permission == .authorized || permission == .limited else {
            throw IosAccessCheck.buildFailure(.photos, access: permission == .restricted ? .restricted : .denied)
        }
        let identifier = Mutex<String?>(nil)
        try await PHPhotoLibrary.shared().performChanges {
            let request = PHAssetCreationRequest.forAsset()
            let options = PHAssetResourceCreationOptions()
            options.originalFilename = media.name
            options.uniformTypeIdentifier = media.type.identifier
            request.addResource(with: media.isVideo ? .video : .photo, fileURL: media.snapshot.url, options: options)
            identifier.withLock { $0 = request.placeholderForCreatedAsset?.localIdentifier }
        }
        guard let id = identifier.withLock({ $0 }) else {
            throw Reasons.fail(.failed, "Photos returned no identifier.")
        }
        return id
    }
}
