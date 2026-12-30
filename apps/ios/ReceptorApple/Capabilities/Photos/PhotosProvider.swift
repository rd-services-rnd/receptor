import Foundation
import ReceptorCore
import ReceptorProtocol

struct PhotosProvider: CapabilityProvider {
    static let exportMaxPx = 2048
    static let exportFolder = "photos"
    static let exportExtension = "jpg"
    static let limitedEmptyText = "(none among the photos \(AppCommandRunner.ownerName) shared with Receptor)"
    static let limitedEmptyNote = "Note: none among the photos \(AppCommandRunner.ownerName) shared with Receptor."
    static let limitedNote = "Note: these are only the photos \(AppCommandRunner.ownerName) shared with Receptor."

    let source: any PhotosSource
    let environment: CommandEnvironment
    let photoSearch: PhotoSearchProvider?
    let photoSheet: PhotoSheetProvider?

    init(
        source: any PhotosSource, environment: CommandEnvironment,
        photoSearch: PhotoSearchProvider? = nil, photoSheet: PhotoSheetProvider? = nil
    ) {
        self.source = source
        self.environment = environment
        self.photoSearch = photoSearch
        self.photoSheet = photoSheet
    }

    var commands: Set<IosCommand> {
        var commands: Set<IosCommand> = [.photosAlbums, .photosSearch, .photosGet]
        if photoSearch != nil { commands.insert(.photosSubjects) }
        if photoSheet != nil { commands.insert(.photosSheet) }
        return commands
    }

    func run(_ call: IosCommandCall, caller: CommandCaller) async -> CommandOutcome {
        if call.command == .photosSubjects, let photoSearch { return await photoSearch.runSubjects(call, caller: caller) }
        if call.command == .photosSheet, let photoSheet { return await photoSheet.run(call, caller: caller) }
        if call.command == .photosSearch, let photoSearch { return await photoSearch.runSearch(call, caller: caller) }
        return await CapabilityRun.run(call, caller: caller, environment: environment, access: (.photos, source)) { printer in
            switch call.command {
            case .photosSearch:
                try search(call, printer: printer)
            case .photosGet:
                try await get(call, printer: printer)
            default:
                try printer.emitList(source.listAlbums().map(Self.buildAlbum), empty: emptyText(), environment: environment)
            }
        }
    }

    private func search(_ call: IosCommandCall, printer: CommandPrinter) throws -> CommandOutcome {
        let time = environment.buildTime()
        let query = PhotoQuery(
            albumId: call.args.findOpt("album"),
            sinceMs: try call.args.findOpt("since").map { try time.parse($0, option: "since", direction: .past) },
            untilMs: try call.args.findOpt("until").map { try time.parse($0, option: "until", direction: .past) },
            limit: printer.limit
        )
        guard let assets = source.search(query) else {
            throw Reasons.fail(.notFound, "No album with id \(query.albumId ?? "").", hint: "Find ids with receptor photos albums.")
        }
        return try printer.emitList(assets.map { Self.buildAsset($0, time: time) }, empty: emptyText(), environment: environment)
    }

    private func get(_ call: IosCommandCall, printer: CommandPrinter) async throws -> CommandOutcome {
        let id = call.positionals[0]
        guard let data = await source.loadImageData(id: id) else {
            throw Reasons.fail(.notFound, "No photo with id \(id).", hint: "Find ids with receptor photos search.")
        }
        let image: RenderedImage
        do {
            image = try ImageRender.render(data, crop: nil, maxPx: Self.exportMaxPx, forceJpeg: true)
        } catch {
            AppLog.record(.photoExportUndecodable)
            throw Reasons.fail(.failed, "Couldn't decode photo \(id).")
        }
        let path = try printer.files.write(image.data, to: printer.outPath ?? Self.buildExportPath(id))
        return printer.emit(CommandRecord([
            "id": .string(id),
            "path": .string(path),
            "width": .count(image.width),
            "height": .count(image.height),
            "size_bytes": .count(image.data.count),
        ])).about(.photo(id: id, copyPath: path))
    }

    private func emptyText() -> String {
        source.findAccess() == .limited ? Self.limitedEmptyText : CommandPrinter.noneText
    }

    static func buildExportPath(_ id: String) -> String {
        let safe = id.map { $0.isLetter || $0.isNumber || $0 == "-" ? $0 : "_" }
        return "\(exportFolder)/\(String(safe)).\(exportExtension)"
    }

    static func buildAlbum(_ album: PhotoAlbum) -> CommandRecord {
        CommandRecord([
            "id": .string(album.id),
            "title": .string(album.title),
            "count": .count(album.count),
            "kind": .string(album.kind.rawValue),
        ])
    }

    static func buildAsset(_ asset: PhotoAsset, time: CommandTime) -> CommandRecord {
        CommandRecord([
            "id": .string(asset.id),
            "time": asset.timeMs.map { .string(time.format($0)) },
            "width": .count(asset.width),
            "height": .count(asset.height),
            "kind": .string(asset.kind.rawValue),
            "favourite": .bool(asset.isFavourite),
        ])
    }
}
