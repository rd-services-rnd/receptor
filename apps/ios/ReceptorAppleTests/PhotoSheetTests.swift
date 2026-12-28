import CoreGraphics
import Foundation
import ImageIO
import ReceptorCore
import ReceptorProtocol
import Testing
@testable import Receptor

@Suite(.serialized)
struct PhotoSheetTests {
    private struct Fixture {
        let search: PhotoSearchProvider
        let standalone: PhotoSheetProvider
        let library: FakePhotoSearchLibrary
        let files = MemoryOutputFiles()

        init(count: Int = 2, output: (any OutputFiles)? = nil, clock: any ReceptorCore.Clock = AdvancingClock()) throws {
            let fixture = PhotoSearchFixture(count: count)
            library = fixture.library
            let environment = CapabilityFixture.buildEnvironment(files: output ?? files)
            search = PhotoSearchProvider(index: fixture.index, library: library, environment: environment)
            standalone = PhotoSheetProvider(
                builder: PhotoSheetBuilder(library: library, clock: clock), library: library, environment: environment
            )
            let tiny = try PhotoSheetTests.preview()
            library.state.withLock { state in
                for asset in state.assets { state.thumbnails[asset.id] = tiny }
            }
        }

        func runSearch(_ args: [String]) async throws -> CommandOutcome {
            let call = try IosCommandCall.parse(argv: ["photos", "search"] + args)
            return await search.runSearch(call, caller: CapabilityFixture.caller)
        }

        func runSheet(_ args: [String]) async throws -> CommandOutcome {
            let argv = args.starts(with: ["photos", "sheet"]) ? args : ["photos", "sheet"] + args
            let call = try IosCommandCall.parse(argv: argv)
            return await standalone.run(call, caller: CapabilityFixture.caller)
        }

        func checkSaved(_ result: CommandOutcome, path: String) throws -> Data {
            #expect(result.problem == nil)
            let bytes = try #require(files.find(path))
            #expect(bytes.starts(with: [0xff, 0xd8, 0xff]))
            #expect(result.subject?.item == .file(path: path, version: FileVersion(sizeBytes: Int64(bytes.count), modifiedMs: nil)))
            return bytes
        }
    }

    private static func preview(width: Int = 2, height: Int = 2, orientation: CGImagePropertyOrientation = .up) throws -> PhotoLoadedImage {
        let context = try #require(CoreGraphicsPhotoSheetRenderer.bitmap(width: width, height: height))
        context.setFillColor(CGColor(gray: 1, alpha: 1))
        context.fill(CGRect(x: 0, y: 0, width: width, height: height))
        context.setFillColor(CGColor(gray: 0, alpha: 1))
        context.fill(CGRect(x: width / 2, y: 0, width: width / 2, height: height))
        return .image(try #require(context.makeImage()), orientation: orientation)
    }

    private func rows(_ result: CommandOutcome) throws -> [JsonValue] {
        try result.output.split(separator: "\n").map { try JsonValue.parseData(Data($0.utf8)) }
    }

    private func brightest(_ image: CGImage, x: Int, y: Int, size: Int = 8) throws -> UInt8 {
        let region = try #require(image.cropping(to: CGRect(x: x, y: y, width: size, height: size)))
        let context = try #require(CGContext(
            data: nil, width: size, height: size, bitsPerComponent: 8, bytesPerRow: size,
            space: CGColorSpaceCreateDeviceGray(), bitmapInfo: CGImageAlphaInfo.none.rawValue
        ))
        context.draw(region, in: CGRect(x: 0, y: 0, width: size, height: size))
        let buffer = try #require(context.data)
        return try withExtendedLifetime(context) {
            try #require(UnsafeRawBufferPointer(start: buffer, count: size * size).max())
        }
    }

    @Test func everyOrientationScalesAndPlacesTheBrightHalfCorrectly() throws {
        guard case .image(let original, _) = try Self.preview(width: 160, height: 80) else {
            Issue.record("Missing source pixels")
            return
        }
        let cases: [(CGImagePropertyOrientation, Bool, Bool)] = [
            (.up, false, true), (.upMirrored, false, false), (.down, false, false), (.downMirrored, false, true),
            (.left, true, false), (.leftMirrored, true, true), (.right, true, true), (.rightMirrored, true, false)
        ]
        for (orientation, portrait, startsBright) in cases {
            let upright = try #require(CoreGraphicsPhotoSheetRenderer.orient(original, orientation: orientation, maxPx: 80))
            #expect(upright.width == (portrait ? 40 : 80))
            #expect(upright.height == (portrait ? 80 : 40))
            let first = try brightest(upright, x: 12, y: 12)
            let last = try brightest(upright, x: upright.width - 20, y: upright.height - 20)
            #expect((first > 220) == startsBright)
            #expect((last > 220) != startsBright)
        }
    }

    @Test(arguments: ["photos sheet p0 p1 --out out/s.jpg", "photos search --sheet out/s.jpg"])
    func oneActivityEntryOpensTheSavedSheet(command: String) async throws {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        let roots = try FileRootsFixture()
        defer { roots.delete() }
        let fixture = try Fixture(output: roots.roots)
        let environment = fixture.search.environment
        let provider = PhotosProvider(
            source: FakePhotosSource(), environment: environment, photoSearch: fixture.search, photoSheet: fixture.standalone
        )
        let store = FileOwnerStore(folder: temporary.folder)
        #expect(store.save(OwnerFixture.buildState(device: [.photos], agent: [.photos])))
        let audit = AuditLog(store: InMemoryAuditStore(), clock: environment.clock)
        let references = ActivityReferences.buildInMemory()
        let flow = CommandFlow(
            ownerStore: store, audit: audit, references: references, clock: environment.clock,
            providers: Dictionary(uniqueKeysWithValues: provider.commands.map { ($0, provider as any CapabilityProvider) }),
            changes: CapabilityProviders.buildChangeProvider(healthOwners: FileHealthOwnerStore(folder: temporary.folder)),
            asker: RecordingAsker(answer: nil), deviceNoun: "iPhone"
        )
        let call = try CapabilityFixture.parse(command)
        let line = "receptor " + command
        let caller = CapabilityFixture.caller
        let result = await flow.decideAndRun(call, line: line, caller: caller)
        flow.record(call, line: line, caller: caller, result: result)
        #expect(result.outcome.exitCode == .ok)
        let entries = audit.recent(limit: 2)
        #expect(entries.map(\.action) == ["cmd"])
        let entry = try #require(entries.first)
        #expect(entry.actor == caller.connectionId)
        let items = try #require(references.findEntry(seq: entry.seq)?.items)
        #expect(items.count == 1)
        let item = try #require(items.first)
        let reader = ActivityItemReader(
            roots: roots.roots, photos: FixedOriginals(answer: .missing, access: FakeAccess(.denied)),
            contacts: FakeContactsSource(access: FakeAccess(.denied), cards: []),
            buildCalendar: { FakeCalendarSource(access: FakeAccess(.denied)) },
            buildReminders: { FakeRemindersSource(items: []) },
            time: ItemTimeText(zone: .gmt, locale: .current)
        )
        guard case .openable(let facts) = await reader.read(item, connectionId: entry.actor, agentName: caller.agentName) else {
            Issue.record("The saved sheet could not be opened from Activity")
            return
        }
        #expect(facts.opening == .file(path: "out/s.jpg"))
        let preview = try #require(await reader.openPreview(facts.opening, connectionId: entry.actor))
        let data = try Data(contentsOf: preview.url)
        #expect(data.starts(with: [0xff, 0xd8, 0xff]))
        let source = try #require(CGImageSourceCreateWithData(data as CFData, nil))
        #expect(CGImageSourceCreateImageAtIndex(source, 0, nil) != nil)
    }

    @Test func standaloneFitsTinyAndRotatedImagesAndWritesOnlyPixels() async throws {
        let fixture = try Fixture()
        let rotated = try Self.preview(width: 80, height: 40, orientation: .right)
        fixture.library.state.withLock { $0.thumbnails["p1"] = rotated }
        let result = try await fixture.runSheet(["photos", "sheet", "p0", "p1", "--json"])
        let path = "out/photo-sheet-1765700000.jpg"
        let data = try fixture.checkSaved(result, path: path)
        let records = try rows(result)
        #expect(records == [.object([
            "path": .string(path), "width": .int(2072), "height": .int(1040), "size_bytes": .count(data.count),
            "photos": .array([
                .object(["number": .int(1), "id": .string("p0")]), .object(["number": .int(2), "id": .string("p1")])
            ])
        ])])
        let source = try #require(CGImageSourceCreateWithData(data as CFData, nil))
        let properties = try #require(CGImageSourceCopyPropertiesAtIndex(source, 0, nil) as? [CFString: Any])
        #expect(properties[kCGImagePropertyGPSDictionary] == nil)
        #expect(properties[kCGImagePropertyIPTCDictionary] == nil)
        if let value = properties[kCGImagePropertyExifDictionary] {
            let exif = try #require(value as? [CFString: Any])
            for key in [
                kCGImagePropertyExifDateTimeOriginal, kCGImagePropertyExifDateTimeDigitized,
                kCGImagePropertyExifLensMake, kCGImagePropertyExifLensModel, kCGImagePropertyExifCameraOwnerName,
                kCGImagePropertyExifBodySerialNumber, kCGImagePropertyExifUserComment
            ] {
                #expect(exif[key] == nil)
            }
        }
        if let value = properties[kCGImagePropertyTIFFDictionary] {
            let tiff = try #require(value as? [CFString: Any])
            for key in [kCGImagePropertyTIFFMake, kCGImagePropertyTIFFModel, kCGImagePropertyTIFFDateTime, kCGImagePropertyTIFFSoftware] {
                #expect(tiff[key] == nil)
            }
        }
        let image = try #require(CGImageSourceCreateImageAtIndex(source, 0, nil))
        #expect(image.width == 2072)
        #expect(image.height == 1040)
        #expect(try brightest(image, x: 128, y: 512) > 180)
        #expect(try brightest(image, x: 1552, y: 300) > 220)
        #expect(try brightest(image, x: 1552, y: 800) < 20)
        #expect(try brightest(image, x: 1100, y: 400) < 65)
    }

    @Test func searchNumbersTheDisplayedMatchesAndSavesOneSheet() async throws {
        for filter in [["--subject", "cat"], ["--text", "sale"], ["--since", "1970-01-01T00:00:01Z"]] {
            let fixture = try Fixture()
            let result = try await fixture.runSearch(filter + ["--sheet", "results.jpg", "--fields", "id,number", "--json"])
            let data = try fixture.checkSaved(result, path: "out/results.jpg")
            let records = try rows(result)
            #expect(records == [
                .object(["id": .string("p1"), "number": .int(1)]), .object(["id": .string("p0"), "number": .int(2)]),
                .object(["note": .string("Note: contact sheet saved to out/results.jpg (2072x1040, \(data.count) bytes).")])
            ])
            #expect(fixture.library.snapshot.loadedIds == ["p1", "p0"])
        }
    }

    @Test func onlyTheFirstFortyEightSearchMatchesAreNumbered() async throws {
        let fixture = try Fixture(count: 50)
        let result = try await fixture.runSearch(["--sheet", "all.jpg", "--json", "--limit", "50"])
        let records = try rows(result)
        let photos = records.filter { $0["id"] != nil }
        #expect(photos.count == 50)
        #expect(photos.prefix(48).compactMap { $0["number"]?.intValue } == Array(1...48))
        #expect(photos.suffix(2).allSatisfy { $0["number"] == nil })
        #expect(fixture.library.snapshot.loadedIds == (2...49).reversed().map { "p\($0)" })
        #expect(records.last?["note"] == .string("Note: contact sheet shows the first 48 photos."))
    }

    @Test func aSingleDisplayedMatchDoesNotIncludeTheLookaheadPhoto() async throws {
        let fixture = try Fixture()
        let result = try await fixture.runSearch(["--sheet", "one.jpg", "--limit", "1", "--fields", "number,id"])
        _ = try fixture.checkSaved(result, path: "out/one.jpg")
        #expect(fixture.library.snapshot.loadedIds == ["p1"])
        #expect(result.output.hasPrefix("number\tid\n1\tp1\nNote: contact sheet saved to out/one.jpg (1040x1040, "))
        #expect(result.output.hasSuffix("Note: there are more. Use --limit for more than 1.\n"))
    }

    @Test func noMatchesDoNotWriteASheet() async throws {
        let fixture = try Fixture()
        let result = try await fixture.runSearch(["--sheet", "empty.jpg", "--subject", "dog"])
        #expect(result.output.contains("Note: no photos matched, so no contact sheet was saved."))
        #expect(result.subject == nil)
        #expect(fixture.files.paths.isEmpty)
    }

    @Test func revokedOrUnreadablePhotosKeepTheirBadgeAndMissingFlag() async throws {
        for revoke in [true, false] {
            let fixture = try Fixture()
            fixture.library.state.withLock {
                if revoke {
                    $0.onLoadThumbnail = { [weak library = fixture.library] _ in
                        library?.state.withLock { $0.allowed = ["p0"] }
                    }
                } else {
                    $0.thumbnails["p1"] = .unreadable
                }
            }
            let result = try await fixture.runSheet(["p0", "p1", "--out", "partial.jpg", "--json"])
            let data = try fixture.checkSaved(result, path: "out/partial.jpg")
            #expect(fixture.library.snapshot.loadedIds == (revoke ? ["p0"] : ["p0", "p1"]))
            let records = try rows(result)
            #expect(records.first?["photos"]?.arrayValue?.last == .object(["number": .int(2), "id": .string("p1"), "missing": .bool(true)]))
            #expect(records.last?["note"] == .string("Note: couldn't open for the sheet: #2 (p1)."))
            let source = try #require(CGImageSourceCreateWithData(data as CFData, nil))
            let image = try #require(CGImageSourceCreateImageAtIndex(source, 0, nil))
            #expect(try brightest(image, x: 1040, y: 8, size: 280) > 220)
            #expect(try brightest(image, x: 1180, y: 500) < 65)
        }
    }

    @Test func noLocalImagesRefusesWithoutWriting() async throws {
        let fixture = try Fixture()
        fixture.library.state.withLock { $0.thumbnails = [:] }
        let result = try await fixture.runSheet(["p0", "p1"])
        #expect(result.problem == .refused(Reasons.fail(.notFound, "Couldn't open any of those photos.", hint: "Find ids with receptor photos search.")))
        #expect(fixture.files.paths.isEmpty)
    }

    @Test func budgetLeavesTheRemainingNumbersEmptyWithoutOpeningThem() async throws {
        let fixture = try Fixture(count: 3, clock: AdvancingClock(stepMs: 8_000))
        let result = try await fixture.runSheet(["p0", "p1", "p2", "--out", "early.jpg"])
        _ = try fixture.checkSaved(result, path: "out/early.jpg")
        #expect(fixture.library.snapshot.loadedIds == ["p0"])
        #expect(result.output.hasSuffix("Note: contact sheet stopped early; 2 photos missing.\n"))
        #expect(!result.output.contains("couldn't open"))
    }

    @Test func invalidCountsAndPathsStopBeforePhotoAccess() async throws {
        let roots = try FileRootsFixture()
        defer { roots.delete() }
        let fixture = try Fixture(output: roots.roots)
        fixture.library.state.withLock { $0.access = .denied }
        for path in ["", "folder/", "../escape.jpg"] {
            let result = try await fixture.runSearch(["--sheet", path])
            let message = path == "../escape.jpg" ? AppFileRoots.outOnlyMessage : "--sheet needs a file path"
            #expect(result.problem == .usage(message))
        }
        let conflict = try await fixture.runSearch(["--sheet", "a.jpg", "--out", "out/a.jpg"])
        #expect(conflict.problem == .usage("--sheet and --out need different file paths"))
        let outside = try await fixture.runSheet(["p0", "p1", "--out", "files/bad.jpg"])
        #expect(outside.problem == .usage(AppFileRoots.outOnlyMessage))
        #expect(throws: IosCommandUsageError.self) { try IosCommandCall.parse(argv: ["photos", "sheet", "p0"]) }
        let long = try await fixture.runSheet(Array(repeating: "p0", count: 49))
        #expect(long.problem == .usage("give at most 48 photo ids"))
        #expect(fixture.library.snapshot.lists == 0)
        #expect(fixture.library.snapshot.loadedIds.isEmpty)
    }

    @Test func cancellationStopsBeforeTheNextThumbnail() async throws {
        let fixture = try Fixture()
        fixture.library.state.withLock { $0.thumbnails["p0"] = .cancelled }
        let builder = PhotoSheetBuilder(library: fixture.library, clock: AdvancingClock())
        await #expect(throws: CancellationError.self) {
            try await builder.build(PhotoSheetRequest(photoIds: ["p0", "p1"], adaptiveColumns: true), deadlineMs: 100)
        }
        #expect(fixture.library.snapshot.loadedIds == ["p0"])
    }
}
