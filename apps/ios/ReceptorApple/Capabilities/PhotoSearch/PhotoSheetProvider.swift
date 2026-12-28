import Foundation
import ReceptorCore
import ReceptorProtocol

struct PhotoSheetProvider: Sendable {
    static let defaultReserveMs: Int64 = 3_000
    let builder: any PhotoSheetBuilding
    let library: any PhotoSearchLibraryAccessing
    let environment: CommandEnvironment
    let reserveMs: Int64

    init(
        builder: any PhotoSheetBuilding, library: any PhotoSearchLibraryAccessing, environment: CommandEnvironment,
        reserveMs: Int64 = PhotoSheetProvider.defaultReserveMs
    ) {
        self.builder = builder
        self.library = library
        self.environment = environment
        self.reserveMs = reserveMs
    }

    func run(_ call: IosCommandCall, caller: CommandCaller) async -> CommandOutcome {
        do {
            let ids = try ContactSheetLayout.validatePhotoIds(call.args.positionals)
            let path = try call.args.findOpt("out").map { try ContactSheetLayout.validateOutputPath($0, optionName: "out") }
                ?? "photo-sheet-\(environment.clock.nowMs() / 1000).jpg"
            let files = try environment.files.scoped(to: caller.connectionId)
            try files.requireWritable(path)
            if let failure = await IosAccessCheck.requireRead(.photos, source: library) { return .refused(failure) }
            let request = PhotoSheetRequest(photoIds: ids, adaptiveColumns: true)
            let sheet = try await builder.build(request, deadlineMs: caller.deadline.reserving(reserveMs).endsAtMs)
            guard sheet.drawnCount > 0 || sheet.timedOutCount > 0 else {
                throw Reasons.fail(.notFound, "Couldn't open any of those photos.", hint: "Find ids with receptor photos search.")
            }
            let saved = try SavedPhotoSheet.write(sheet, to: path, files: files)
            let printer = CommandPrinter.photoPrinter(command: .photosSheet, args: call.args, files: files, limit: 1)
            return CommandOutcome.ok(printer.render(saved.record) + printer.renderNotes(saved.notes)).about(saved.item)
        } catch let error as UsageError {
            return .usage(.photosSheet, message: error.message)
        } catch let failure as CommandFailure {
            return .refused(failure)
        } catch {
            AppLog.record(.capabilityFailed)
            return .refused(Reasons.fail(.failed, "iOS couldn't finish photos sheet."))
        }
    }
}

struct SavedPhotoSheet {
    let path: String
    let sheet: PhotoSheetResult

    static func write(
        _ sheet: PhotoSheetResult, to path: String, files: any OutputFiles
    ) throws -> Self {
        try Task.checkCancellation()
        let writtenPath = try files.write(sheet.jpeg, to: path)
        return Self(path: writtenPath, sheet: sheet)
    }

    var item: ActivityItem {
        .file(path: path, version: FileVersion(sizeBytes: Int64(sheet.jpeg.count), modifiedMs: nil))
    }

    var notes: [String] {
        ContactSheetLayout.formatSheetNotes(unopened: sheet.unopened, timedOutCount: sheet.timedOutCount)
    }

    var record: CommandRecord {
        let photos = sheet.entries.map { entry -> JsonValue in
            var fields: [String: JsonValue] = ["number": .count(entry.number), "id": .string(entry.id)]
            if entry.isMissing { fields["missing"] = .bool(true) }
            return .object(fields)
        }
        return CommandRecord([
            "path": .string(path), "width": .count(sheet.width), "height": .count(sheet.height),
            "size_bytes": .count(sheet.jpeg.count), "photos": .array(photos)
        ])
    }
}

extension CommandPrinter {
    static func photoPrinter(command: IosCommand, args: ParsedArgs, files: any OutputFiles, limit: Int) -> CommandPrinter {
        let fields = args.findOpt("fields").map {
            $0.split(separator: ",").map { $0.trimmingCharacters(in: .whitespaces) }.filter { !$0.isEmpty }
        }
        return CommandPrinter(
            command: command, isJson: args.hasFlag("json"), fields: fields, limit: limit,
            outPath: args.findOpt("out"), files: files
        )
    }

    func renderNotes(_ notes: [String]) -> String {
        notes.map { (isJson ? CommandRecord(["note": .string($0)]).toJsonLine() : $0) + "\n" }.joined()
    }
}
