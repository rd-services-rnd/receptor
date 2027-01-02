import CryptoKit
import Foundation
import ReceptorCore
import ReceptorProtocol

struct AppFileViewer: ReceptorFileViewer {
    static let askedCommand = IosCommand.filesRead

    var camera: CameraPreview?
    let roots: AppFileRoots
    let readOwnerState: @Sendable () -> OwnerState
    let audit: AuditLog
    let references: ActivityReferences
    let clock: any Clock
    let asker: any OwnerAsking
    var onUse: AgentUseHandler = { _ in }

    func view(input: ViewInput, arguments: [String: JsonValue], context: ToolContext) async throws -> ToolResult {
        let principal = context.principal
        let caller = CommandCaller(
            connectionId: principal.connectionId,
            agentName: principal.clientName,
            deadline: CallDeadline(arrivedAtMs: clock.nowMs()),
            grant: principal.grant
        )
        if let camera, await !camera.isCurrent(caller.connectionId, caller.grant) {
            return IosCommandOutput.buildRefusalResult(CameraStop.cancelled.buildFailure())
        }
        let state = readOwnerState()
        if let refusal = findPauseRefusal(state, connectionId: principal.connectionId) {
            return refuse(refusal, clientName: principal.clientName)
        }
        guard let root = AppFileRoots.findRoot(input.path) else {
            return ViewResults.build(ShownFile(.outsideRoots(path: input.path)))
        }
        if let refusal = findAbilityRefusal(state, path: input.path, connectionId: principal.connectionId) {
            return refuse(refusal, clientName: principal.clientName)
        }
        guard let roots = findScopedRoots(connectionId: principal.connectionId),
              root == .shared || roots.findLocation(input.path) != nil else {
            return ViewResults.build(ShownFile(.outsideRoots(path: input.path)))
        }
        do {
            guard isAskNeeded(state, connectionId: principal.connectionId) else {
                return ViewResults.build(try showRecorded(input, roots: roots, connectionId: principal.connectionId) { _, _ in true })
            }
            switch try findViewedFile(input.path, roots: roots) {
            case .refused(let shown):
                return ViewResults.build(shown)
            case .ready(let file):
                if let saved = await camera?.findPhoto(for: caller, path: file.agentPath),
                   let bytes = try findPhoto(file, roots: roots, saved: saved),
                   await camera?.findPhoto(for: caller, path: file.agentPath) == saved {
                    let shown = try showRecorded(input, roots: roots, connectionId: caller.connectionId, photo: bytes) { _, _ in true }
                    guard await camera?.findPhoto(for: caller, path: file.agentPath) == saved else {
                        return IosCommandOutput.buildRefusalResult(CameraStop.cancelled.buildFailure())
                    }
                    return ViewResults.build(shown)
                }
                let line = try ViewRequestLine.build(agentPath: file.agentPath, input: input, arguments: arguments)
                if let failure = await ask(file, requestLine: line, caller: caller) {
                    return IosCommandOutput.buildRefusalResult(failure)
                }
                let shown = try showRecorded(input, roots: roots, connectionId: principal.connectionId) { url, location in
                    findViewedFile(url, of: location, roots: roots) == .ready(file)
                }
                return ViewResults.build(shown)
            }
        } catch let failure as CommandFailure {
            return IosCommandOutput.buildRefusalResult(failure)
        } catch let error as ToolInputError {
            return ViewResults.build(ShownFile(.inputRefused(message: error.message)))
        }
    }

    private func findScopedRoots(connectionId: String) -> AppFileRoots? {
        do {
            return try roots.scopedRoots(to: connectionId)
        } catch {
            AppLog.record(.agentOutFolderUnnamed)
            return nil
        }
    }

    private func findViewedFile(_ path: String, roots: AppFileRoots) throws -> ViewedFileAnswer {
        let location = try roots.openLocation(path)
        defer { location.endAccess() }
        return try location.read { url in findViewedFile(url, of: location, roots: roots) }
    }

    private func findViewedFile(_ url: URL, of location: AppFileLocation, roots: AppFileRoots) -> ViewedFileAnswer {
        if let refused = findMissingOrFolder(url, path: location.agentPath) {
            return .refused(refused)
        }
        do {
            return .ready(try ViewedFile.read(url, of: location, roots: roots))
        } catch {
            AppLog.record(.viewReadFailed)
            return .refused(ShownFile(.unreadable(path: location.agentPath)))
        }
    }

    private func findPhoto(_ file: ViewedFile, roots: AppFileRoots, saved: CameraSession.Photo) throws -> Data? {
        guard file.version.sizeBytes == saved.sizeBytes else { return nil }
        let location = try roots.openLocation(file.agentPath)
        defer { location.endAccess() }
        return try location.read { url in
            do {
                let handle = try FileHandle(forReadingFrom: url)
                defer { closeAndLogFailure(handle) }
                guard let bytes = try handle.read(upToCount: saved.sizeBytes + 1),
                      bytes.count == saved.sizeBytes, Data(SHA256.hash(data: bytes)) == saved.digest else { return nil }
                return bytes
            } catch {
                AppLog.record(.viewReadFailed)
                return nil
            }
        }
    }

    private func showRecorded(
        _ input: ViewInput,
        roots: AppFileRoots,
        connectionId: String,
        photo: Data? = nil,
        isApproved: (URL, AppFileLocation) -> Bool
    ) throws -> ShownFile {
        let location = try roots.openLocation(input.path)
        defer { location.endAccess() }
        let entry = audit.record(
            actor: connectionId,
            action: McpToolName.view.rawValue,
            detail: location.agentPath,
            outcome: AuditLog.okOutcome
        )
        return try location.read { url in
            guard isApproved(url, location) else {
                return ShownFile(.missing(path: location.agentPath))
            }
            if let ability = AppFileRoots.findAbility(input.path) {
                onUse(.view(ability, connectionId: connectionId))
            }
            if LocalFile.isFile(url), let item = location.buildActivityItem(readingFrom: url) {
                references.add(ActivitySubject(item: item), to: entry)
            }
            if let photo { return showImage(location, input: input, photo: photo) }
            return show(AppFileLocation(root: location.root, url: url, agentPath: location.agentPath), input: input)
        }
    }

    func show(_ location: AppFileLocation, input: ViewInput) -> ShownFile {
        let path = location.agentPath
        if let refused = findMissingOrFolder(location.url, path: path) {
            return refused
        }
        do {
            let handle = try FileHandle(forReadingFrom: location.url)
            defer { closeAndLogFailure(handle) }
            let head = try handle.read(upToCount: ViewTextReader.sniffBytes) ?? Data()
            if ImageRender.isImage(head) {
                return showImage(location, input: input)
            }
            if ViewTextReader.isBinary(head) {
                let sizeBytes = try handle.seekToEnd()
                return ShownFile(.binary(path: path, sizeBytes: Int64(sizeBytes)))
            }
            let range: ViewInput.LineRange
            switch input.lines {
            case .success(let lines): range = lines
            case .failure(let error): return ShownFile(.inputRefused(message: error.message))
            }
            try handle.seek(toOffset: 0)
            let slice = try ViewTextReader.read(handle, range: range)
            return ShownFile(.text(first: slice.first, last: slice.last, more: slice.more, cut: slice.cut), bytes: Data(slice.text.utf8))
        } catch {
            AppLog.record(.viewReadFailed)
            return ShownFile(.unreadable(path: path))
        }
    }

    private func findMissingOrFolder(_ url: URL, path: String) -> ShownFile? {
        guard FileManager.default.fileExists(atPath: url.path(percentEncoded: false)) else {
            return ShownFile(.missing(path: path))
        }
        return LocalFile.isFolder(url) ? ShownFile(.folder(path: path)) : nil
    }

    private func showImage(_ location: AppFileLocation, input: ViewInput, photo: Data? = nil) -> ShownFile {
        let path = location.agentPath
        let crop: ViewInput.Crop?
        switch input.crop {
        case .success(let value): crop = value
        case .failure(let error): return ShownFile(.inputRefused(message: error.message))
        }
        do {
            let image = try photo.map { try ImageRender.render($0, crop: crop, maxPx: input.maxPx, forceJpeg: false) }
                ?? ImageRender.render(fileAt: location.url, crop: crop, maxPx: input.maxPx, forceJpeg: false)
            let outcome = ViewOutcome.image(
                path: path,
                mimeType: image.mimeType,
                width: image.width,
                height: image.height,
                sourceWidth: image.sourceWidth,
                sourceHeight: image.sourceHeight,
                crop: crop?.toArray()
            )
            return ShownFile(outcome, bytes: image.data)
        } catch ImageRenderFailure.cropOutside(let width, let height) {
            return ShownFile(.inputRefused(message: "crop must fit inside the \(width)×\(height) image"))
        } catch {
            AppLog.record(.viewImageUndecodable)
            return ShownFile(.undecodable(path: path))
        }
    }

    private func isAskNeeded(_ state: OwnerState, connectionId: String) -> Bool {
        guard let agent = state.findAgent(connectionId),
              case .ask = IosCommandGate.decideByMode(tier: Self.askedCommand.tier, settings: agent.record.settings)
        else {
            return false
        }
        return true
    }

    private func ask(_ file: ViewedFile, requestLine: String, caller: CommandCaller) async -> CommandFailure? {
        let question = OwnerQuestion(
            command: Self.askedCommand,
            abilities: [Self.askedCommand.ability].compactMap { $0 },
            requestLine: requestLine,
            auditLine: "\(McpToolName.view.rawValue) \(file.agentPath)",
            subject: .view(file.place)
        )
        if let failure = await asker.ask(question, caller: caller) {
            return failure
        }
        let now = readOwnerState()
        let refusal = findPauseRefusal(now, connectionId: caller.connectionId)
            ?? findAbilityRefusal(now, path: file.agentPath, connectionId: caller.connectionId)
        return refusal?.buildFailure(ownerName: AppCommandRunner.ownerName, clientName: caller.agentName)
    }

    private func findPauseRefusal(_ state: OwnerState, connectionId: String) -> IosGateRefusal? {
        if state.pause.isPaused {
            return .pausedEverywhere
        }
        guard let agent = state.findAgent(connectionId), !agent.pause.isPaused else {
            return .agentPaused
        }
        return nil
    }

    private func findAbilityRefusal(_ state: OwnerState, path: String, connectionId: String) -> IosGateRefusal? {
        guard let ability = AppFileRoots.findAbility(path) else {
            return nil
        }
        if !state.usableDeviceAbilities.contains(ability) {
            return .deviceAbilityOff(ability)
        }
        if state.findAgent(connectionId)?.abilities.contains(ability) != true {
            return .agentAbilityOff(ability)
        }
        return nil
    }

    private func refuse(_ refusal: IosGateRefusal, clientName: String) -> ToolResult {
        IosCommandOutput.buildRefusalResult(refusal.buildFailure(ownerName: AppCommandRunner.ownerName, clientName: clientName))
    }

    private func closeAndLogFailure(_ handle: FileHandle) {
        do {
            try handle.close()
        } catch {
            AppLog.record(.viewCloseFailed)
        }
    }
}
