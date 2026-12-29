import Foundation
import ReceptorCore
import ReceptorProtocol

struct PhotoSearchProvider: Sendable {
    let index: PhotoSearchIndex
    let library: any PhotoSearchLibraryAccessing
    let environment: CommandEnvironment
    let sheetBuilder: any PhotoSheetBuilding
    let ownerName: String

    init(
        index: PhotoSearchIndex, library: any PhotoSearchLibraryAccessing, environment: CommandEnvironment,
        sheetBuilder: (any PhotoSheetBuilding)? = nil,
        ownerName: String = AppCommandRunner.ownerName
    ) {
        self.index = index
        self.library = library
        self.environment = environment
        self.sheetBuilder = sheetBuilder ?? PhotoSheetBuilder(library: library, clock: environment.clock)
        self.ownerName = ownerName
    }

    func runSubjects(_ call: IosCommandCall, caller: CommandCaller) async -> CommandOutcome {
        do {
            let records = await index.listKnownSubjects().map { CommandRecord(["subject": .string($0)]) }
            let files = try environment.files.scoped(to: caller.connectionId)
            let printer = CommandPrinter.photoPrinter(command: .photosSubjects, args: call.args, files: files, limit: Int.max)
            return try printer.emitList(records, environment: environment)
        } catch {
            return CapabilityRun.toOutcome(error, command: .photosSubjects)
        }
    }

    func runSearch(_ call: IosCommandCall, caller: CommandCaller) async -> CommandOutcome {
        do {
            let args = call.args
            let files = try environment.files.scoped(to: caller.connectionId)
            let sheetPath = try args.findOpt("sheet").map { try ContactSheetLayout.validateOutputPath($0, optionName: "sheet") }
            if let sheetPath {
                try files.requireWritable(sheetPath)
                if let out = args.findOpt("out"), Self.outputName(out) == Self.outputName(sheetPath) {
                    throw UsageError("--sheet and --out need different file paths")
                }
            }
            if let failure = await IosAccessCheck.requireRead(.photos, source: library) { return .refused(failure) }
            let subject = args.findOpt(PhotoSearchSwitch.subject.key)
            let text = args.findOpt(PhotoSearchSwitch.text.key)
            let settings = await index.readSettings()
            if let failure = settings.findRefusal(needsSubject: subject != nil, needsText: text != nil, ownerName: ownerName) {
                return .refused(failure)
            }
            if let subject { _ = try PhotoSubjects.requireKnown(subject, knownSubjects: await index.listKnownSubjects()) }
            if let text { _ = try PhotoTextSearch.parseQueryTerms(text) }
            let time = environment.buildTime()
            let since = try args.findOpt("since").map { try time.parse($0, option: "since", direction: .past) }
            let until = try args.findOpt("until").map { try time.parse($0, option: "until", direction: .past) }
            let limit = try ListLimit.find(.photosSearch).apply(args.findInt("limit"))
            let request = PhotoSearchRequest(
                albumId: args.findOpt("album"), subject: subject, text: text, sinceMs: since, untilMs: until, limit: limit + 1
            )
            let printer = CommandPrinter.photoPrinter(command: .photosSearch, args: args, files: files, limit: limit)
            guard let result = try await index.search(request) else {
                throw Reasons.fail(.notFound, "No album with id \(request.albumId ?? "").", hint: "Find ids with receptor photos albums.")
            }
            let displayed = Array(result.hits.prefix(limit))
            var notes: [String] = []
            var saved: SavedPhotoSheet?
            if let sheetPath {
                let ids = displayed.prefix(ContactSheetLayout.maxSheetPhotos).map(\.photo.id)
                if ids.isEmpty {
                    notes.append(ContactSheetLayout.noMatchSheetNote)
                } else {
                    let sheet = try await saveSheet(ids, path: sheetPath, files: files, caller: caller)
                    saved = sheet
                    notes.append(ContactSheetLayout.formatSavedNote(writtenPath: sheet.path, sheet: sheet.sheet))
                    if ids.count == ContactSheetLayout.maxSheetPhotos && result.hits.count > ids.count {
                        notes.append(ContactSheetLayout.truncatedNote)
                    }
                    notes += sheet.notes
                }
            }
            if result.hits.count > limit { notes.append(ListLimit.buildMoreNote(shown: limit)) }
            if library.findAccess() == .limited, !displayed.isEmpty || printer.isJson {
                notes.append(displayed.isEmpty ? PhotosProvider.limitedEmptyNote : PhotosProvider.limitedNote)
            }
            if subject == nil, text == nil, sheetPath == nil, let note = settings.dateOnlyNote(hasAlbum: request.albumId != nil) { notes.append(note) }
            notes += result.coverage.formatNotes()
            return try emit(displayed, coverage: result.coverage, time: time, printer: printer, notes: notes, saved: saved)
        } catch {
            return CapabilityRun.toOutcome(error, command: .photosSearch)
        }
    }

    private static func outputName(_ path: String) -> String {
        let trimmed = path.trimmingCharacters(in: .whitespaces)
        let name = trimmed.dropFirst(trimmed.hasPrefix("~/") ? 2 : 0)
        let parts = name.lowercased().split(separator: "/").filter { $0 != "." }
        return parts.dropFirst(parts.first == "out" ? 1 : 0).joined(separator: "/")
    }

    private func saveSheet(_ ids: [String], path: String, files: any OutputFiles, caller: CommandCaller) async throws -> SavedPhotoSheet {
        let request = PhotoSheetRequest(photoIds: ids, adaptiveColumns: false)
        let sheet = try await sheetBuilder.build(request, deadlineMs: caller.deadline.reserving(PhotoSheetProvider.defaultReserveMs).endsAtMs)
        return try SavedPhotoSheet.write(sheet, to: path, files: files)
    }

    private func emit(
        _ displayed: [PhotoSearchHit], coverage: PhotoSearchCoverage, time: CommandTime,
        printer: CommandPrinter, notes: [String], saved: SavedPhotoSheet?
    ) throws -> CommandOutcome {
        let numbered = saved?.sheet.entries.count ?? 0
        let records = displayed.enumerated().map { index, hit in
            let photo = hit.photo
            let asset = PhotoAsset(
                id: photo.id, timeMs: photo.takenAtMs, width: photo.width, height: photo.height,
                kind: PhotoKind(rawValue: photo.kind.rawValue) ?? .other, isFavourite: photo.isFavourite
            )
            let metadata = PhotosProvider.buildAsset(asset, time: time)
            let matches = CommandRecord([
                "labels": .texts(hit.matchedLabels), "snippet": .text(hit.snippet),
                "number": index < numbered ? .count(index + 1) : nil
            ])
            return CommandRecord(fields: metadata.fields + matches.fields)
        }
        let output: String
        if records.isEmpty && !printer.isJson && (!coverage.isComplete || coverage.unreadablePhotoCount > 0) {
            output = coverage.searchedCount == 0 ? "" : "(no matches in the photos searched so far)\n"
        } else {
            let empty = library.findAccess() == .limited ? PhotosProvider.limitedEmptyText : CommandPrinter.noneText
            output = try printer.emitList(records, empty: empty, environment: environment).output
        }
        let outcome = CommandOutcome.ok(output + printer.renderNotes(notes))
        guard let saved else { return outcome }
        return outcome.about(saved.item)
    }
}
