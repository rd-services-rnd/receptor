import Foundation
import ReceptorCore
import ReceptorProtocol

struct FilesFetchProvider: CapabilityProvider {
    let roots: AppFileRoots
    let fetch: FilesFetchRun
    let findOrigin: @Sendable () async -> String?
    let audit: AuditLog
    let references: ActivityReferences
    let environment: CommandEnvironment

    var commands: Set<IosCommand> {
        [.filesFetch]
    }

    func run(_ call: IosCommandCall, caller: CommandCaller) async -> CommandOutcome {
        await CapabilityRun.run(call, caller: caller, environment: environment) { printer in
            let origin = await findOrigin()
            let input = try FilesFetchInput.parse(call, origin: origin)
            let scoped = try roots.scopedRoots(to: caller.connectionId)
            guard scoped.isOutFolder(input.folder) else {
                throw Reasons.fail(.failed, FilesFetchInput.foreignFolderMessage)
            }
            let audit = self.audit
            let references = self.references
            let connectionId = caller.connectionId
            let fetched = try await fetch.run(
                input,
                connectionId: connectionId,
                saveNewFile: { file, path in try scoped.moveNew(file, to: path) },
                recordFetch: { source, outcome, savedPath in
                    let entry = audit.record(actor: connectionId, action: OwnerAuditAction.filesFetch.key, detail: source, outcome: outcome)
                    if let item = savedPath.flatMap(scoped.findLocation)?.buildActivityItem() {
                        references.add(ActivitySubject(item: item), to: entry)
                    }
                }
            )
            return printer.emit(CommandRecord([
                "path": .string(fetched.path),
                "source": .string(fetched.source.value),
            ]))
        }
    }
}
