import Foundation
import ReceptorCore
import ReceptorProtocol

struct FilesProvider: CapabilityProvider {
    static let maxReadBytes = 64 * 1024
    static let folderKind = "folder"
    static let fileKind = "file"
    private static let nul: UInt8 = 0

    let roots: AppFileRoots
    let environment: CommandEnvironment

    var commands: Set<IosCommand> {
        [.filesList, .filesRead, .filesHash]
    }

    func run(_ call: IosCommandCall, caller: CommandCaller) async -> CommandOutcome {
        await CapabilityRun.run(call, caller: caller, environment: environment) { printer in
            let scoped = FilesProvider(roots: try roots.scopedRoots(to: caller.connectionId), environment: environment)
            switch call.command {
            case .filesRead:
                return try scoped.read(call, printer: printer)
            case .filesHash:
                return scoped.hash(call, printer: printer)
            default:
                return try scoped.list(call, printer: printer)
            }
        }
    }

    private func list(_ call: IosCommandCall, printer: CommandPrinter) throws -> CommandOutcome {
        let time = environment.buildTime()
        let sinceMs = try call.args.findOpt("since").map { try time.parse($0, option: "since", direction: .past) }
        let filter = FileListFilter(sinceMs: sinceMs, limit: printer.limit)
        guard let path = call.positionals.first else {
            let records = try AppFileRoot.allCases.flatMap { try listRoot($0, time: time, filter: filter) }
            return try printer.emitList(records, environment: environment)
        }
        if AppFileRoots.isSharedRoot(path) {
            return try printer.emitList(try listRoot(.shared, time: time, filter: filter), environment: environment)
        }
        let location = try roots.getLocation(path)
        defer { location.endAccess() }
        guard location.isFolder else {
            return printer.emit(buildRecord(location, facts: try readFacts(location.url), time: time))
        }
        return try printer.emitList(try listChildren(location, time: time, filter: filter), environment: environment)
    }

    private func read(_ call: IosCommandCall, printer: CommandPrinter) throws -> CommandOutcome {
        let location = try roots.getLocation(call.positionals[0])
        defer { location.endAccess() }
        guard !location.isFolder else {
            throw FileReachText.buildFolder(location.agentPath)
        }
        return try location.read { url in
            let subject = location.buildActivityItem(readingFrom: url).map { ActivitySubject(item: $0) }
            return try read(url, agentPath: location.agentPath, printer: printer).about(subject)
        }
    }

    private func read(_ url: URL, agentPath: String, printer: CommandPrinter) throws -> CommandOutcome {
        let sizeBytes = try LocalFile.readVersion(url).sizeBytes
        if let out = printer.outPath {
            let written = try printer.files.copy(url, to: out)
            return .ok("\(sizeBytes) bytes written to \(written)\n")
        }
        guard sizeBytes <= Self.maxReadBytes else {
            throw Reasons.fail(
                .failed,
                "Receptor can't print \(agentPath), because it's too big (\(sizeBytes / 1024) KB).",
                hint: "Use view with lines, or --out."
            )
        }
        let data = try Data(contentsOf: url)
        guard !data.contains(Self.nul), let text = String(data: data, encoding: .utf8) else {
            throw Reasons.fail(.failed, "Receptor can't print \(agentPath), because it isn't text (\(data.count) bytes).", hint: "Use view for images.")
        }
        return .ok(text)
    }

    private func listRoot(_ root: AppFileRoot, time: CommandTime, filter: FileListFilter) throws -> [CommandRecord] {
        guard root == .shared else {
            return try roots.findLocation(root.name).map { try listChildren($0, time: time, filter: filter) } ?? []
        }
        return roots.listSharedItems().prefix(filter.limit).map { item in
            CommandRecord([
                "path": .string(item.agentPath),
                "kind": .string(item.isFolder ? Self.folderKind : Self.fileKind),
            ])
        }
    }

    private func listChildren(_ folder: AppFileLocation, time: CommandTime, filter: FileListFilter) throws -> [CommandRecord] {
        guard FileManager.default.fileExists(atPath: folder.url.path(percentEncoded: false)) else {
            return []
        }
        return try folder.read { folderUrl in
            var records: [CommandRecord] = []
            for name in try CloudFiles.listNames(in: folderUrl) where records.count < filter.limit {
                guard let child = roots.findChild(name, of: folder) else {
                    continue
                }
                let facts = try readFacts(child.url)
                if filter.admits(facts.modifiedMs) {
                    records.append(buildRecord(child, facts: facts, time: time))
                }
            }
            return records
        }
    }

    private func buildRecord(_ location: AppFileLocation, facts: FileFacts, time: CommandTime) -> CommandRecord {
        CommandRecord([
            "path": .string(location.agentPath),
            "kind": .string(facts.isFolder ? Self.folderKind : Self.fileKind),
            "size_bytes": facts.isFolder ? nil : facts.sizeBytes.map(JsonValue.count),
            "modified": facts.modifiedMs.map { .string(time.format($0)) },
        ])
    }

    private func readFacts(_ url: URL) throws -> FileFacts {
        guard FileManager.default.fileExists(atPath: url.path(percentEncoded: false)) else {
            return FileFacts(isFolder: false, sizeBytes: nil, modifiedMs: nil)
        }
        let values = try url.resourceValues(forKeys: [.isDirectoryKey, .fileSizeKey, .contentModificationDateKey])
        return FileFacts(
            isFolder: values.isDirectory ?? false,
            sizeBytes: values.fileSize,
            modifiedMs: values.contentModificationDate.map(CommandTime.toMs)
        )
    }
}

private struct FileListFilter {
    let sinceMs: Int64?
    let limit: Int

    func admits(_ modifiedMs: Int64?) -> Bool {
        guard let sinceMs, let modifiedMs else {
            return true
        }
        return modifiedMs >= sinceMs
    }
}

private struct FileFacts {
    let isFolder: Bool
    let sizeBytes: Int?
    let modifiedMs: Int64?
}
