import Foundation
import ReceptorCore
import ReceptorProtocol
import Testing
@testable import Receptor

struct PhotoSearchProviderTests {
    @Test func failedPreviewKeepsPreviouslyRecognisedText() async throws {
        let fixture = PhotoSearchFixture()
        _ = try await fixture.search("--text", "sale")
        fixture.analyzer.state.withLock { $0.failed = true }
        let subject = try await fixture.search("--subject", "cat")
        #expect(subject.output == "Note: 1 photo couldn't be read.\n")
        let text = try await fixture.search("--text", "sale", "--fields", "id")
        #expect(text.output == "id\np0\n")
        #expect(fixture.analyzer.snapshot.ids == ["p0", "p0"])
    }

    @Test func plainSearchFetchesAndRechecksOnlyHitsIncludingLookahead() async throws {
        let plain = PhotoSearchFixture(count: 50, enabled: false)
        let result = try await plain.search("--since", "1970-01-01T00:00:01Z", "--limit", "2", "--fields", "id")
        #expect(result.output.hasPrefix("id\np49\np48\n"))
        #expect(plain.library.snapshot.listLimits == [3])
        #expect(plain.library.snapshot.permittedChecks == [["p49", "p48", "p47"]])
        let indexed = PhotoSearchFixture(count: 50)
        _ = try await indexed.search("--subject", "cat", "--limit", "2")
        #expect(indexed.library.snapshot.listLimits == [nil])
    }

    @Test func unreadableFullImageKeepsPreviewLabelsAndWaitsForRevision() async throws {
        let fixture = PhotoSearchFixture()
        fixture.analyzer.state.withLock { $0.textUnreadable = true }
        await fixture.update()
        let subject = try await fixture.search("--subject", "cat", "--fields", "id")
        #expect(subject.output == "id\np0\n")
        let text = try await fixture.search("--text", "sale")
        #expect(text.output == "Note: 1 photo couldn't be read.\n")
        #expect(fixture.analyzer.snapshot.ids == ["p0"])
        fixture.analyzer.state.withLock { $0.revision = "2" }
        _ = try await fixture.search("--text", "sale")
        #expect(fixture.analyzer.snapshot.ids == ["p0", "p0"])
        #expect(fixture.storage.findRow(id: "p0")?.labels?.first?.text == "Cat")
    }

    @Test func switchesRefuseBeforeValidationOrReading() async throws {
        let fixture = PhotoSearchFixture(enabled: false)
        for (args, problem, action) in [
            (["--subject", "?"], "subject search is", "subject search"),
            (["--text", " "], "text search is", "text search"),
            (["--subject", "?", "--text", " "], "subject and text search are", "search")
        ] {
            let call = try IosCommandCall.parse(argv: ["photos", "search"] + args)
            let result = await fixture.provider.runSearch(call, caller: CapabilityFixture.caller)
            #expect(result.problem == .refused(Reasons.fail(
                .abilityOff, "Photo \(problem) off on this phone.", hint: "\(PhotoSearchCopy.lookThroughSheets) To search all of them, Owner can turn photo \(action) on in Receptor."
            )))
        }
        #expect(fixture.library.snapshot.lists == 0)
        let dates = try await fixture.search("--fields", "id")
        #expect(dates.output == "id\np0\nNote: subject and text search are off on this phone, so these are filtered by date only. "
            + "\(PhotoSearchCopy.lookThroughSheets) To search all of them, the owner can turn search on in Receptor.\n")
        let albumDates = try await fixture.search("--album", "album", "--fields", "id")
        #expect(albumDates.output == "id\np0\nNote: subject and text search are off on this phone, so these are filtered by date and album only. "
            + "\(PhotoSearchCopy.lookThroughSheets) To search all of them, the owner can turn search on in Receptor.\n")
        #expect(fixture.storage.snapshot.reads == 0)
    }

    @Test func catalogueNeedsNeitherAccessNorSearchAndSearchAndSheetCountAsOthersWords() async throws {
        let fixture = PhotoSearchFixture(enabled: false)
        fixture.library.state.withLock { $0.access = .denied }
        let call = try IosCommandCall.parse(argv: ["photos", "subjects", "--json"])
        let result = await fixture.provider.runSubjects(call, caller: CapabilityFixture.caller)
        #expect(result.output == "{\"subject\":\"Cat\"}\n{\"subject\":\"Dog\"}\n")
        #expect(fixture.analyzer.snapshot.ids.isEmpty)
        #expect(fixture.library.snapshot.lists == 0)
        #expect(IosCommand.photosSubjects.othersWords == .none)
        #expect(IosCommand.photosSearch.othersWords == .inItems(of: IosAbility.photos.label))
        #expect(IosCommand.photosSheet.othersWords == .inItems(of: IosAbility.photos.label))
        #expect(throws: IosCommandUsageError.self) { try IosCommandCall.parse(argv: ["photos", "subjects", "--limit", "1"]) }
    }

    @Test func invalidQueriesStopBeforeListingPhotos() async throws {
        let fixture = PhotoSearchFixture()
        let unknown = try await fixture.search("--subject", "ca")
        #expect(unknown.problem == .usage("Unknown subject 'ca'. Closest: Cat, Dog. Run 'receptor photos subjects' to see all."))
        let blank = try await fixture.search("--text", " ")
        #expect(blank.problem == .usage("--text needs at least one word"))
        #expect(fixture.library.snapshot.lists == 0)
    }

    @Test func albumDatesLimitAndOutputUseTheRealProvider() async throws {
        let fixture = PhotoSearchFixture(count: 3)
        let album = try await fixture.search("--album", "album", "--fields", "id")
        #expect(album.output == "id\np0\n")
        let missing = try await fixture.search("--album", "missing")
        #expect(missing.problem == .refused(Reasons.fail(.notFound, "No album with id missing.", hint: "Find ids with receptor photos albums.")))
        let result = try await fixture.search(
            "--subject", "cat", "--text", "sale", "--since", "1970-01-01T00:00:01Z",
            "--until", "1970-01-01T00:00:02Z", "--limit", "1", "--json"
        )
        #expect(result.output == """
            {"id":"p1","time":"1970-01-01T00:00:02Z","width":40,"height":30,"kind":"photo","favourite":false,"labels":["Cat"],"snippet":"sale today"}
            {"note":"Note: there are more. Use --limit for more than 1."}

            """)
        #expect(fixture.analyzer.snapshot.ids == ["p1", "p0"])
        let call = try CapabilityFixture.parse("photos search --limit 1 --fields id")
        let direct = await fixture.provider.runSearch(call, caller: CapabilityFixture.caller)
        #expect(direct.output == "id\np2\nNote: there are more. Use --limit for more than 1.\n")
    }

    @Test func revokingAccessDuringAnalysisExcludesThePhoto() async throws {
        for access in [IosAccess.limited, .denied] {
            let fixture = PhotoSearchFixture()
            fixture.analyzer.state.withLock {
                $0.onAnalyze = { [library = fixture.library] in
                    library.state.withLock {
                        $0.access = access
                        $0.allowed = []
                    }
                }
            }
            let result = try await fixture.search("--text", "sale")
            #expect(!result.output.contains("p0"))
            #expect(!result.output.contains("sale today"))
            #expect(fixture.storage.findRow(id: "p0") == nil)
            if access == .limited { #expect(result.output == PhotosProvider.limitedEmptyText + "\n") }
            if access == .denied { #expect(result.problem != nil) }
        }
    }

    @Test func disablingSearchDuringAnalysisCannotRestoreClearedRows() async throws {
        let fixture = PhotoSearchFixture()
        fixture.analyzer.state.withLock {
            $0.onAnalyze = { [index = fixture.index] in
                do { _ = try await index.setSwitch(.text, isOn: false) }
                catch { Issue.record("Could not disable text search") }
            }
        }
        let result = try await fixture.search("--text", "sale")
        #expect(result.problem != nil)
        #expect(fixture.storage.findRow(id: "p0") == nil)
    }

    @Test func snippetsNeverExposeHiddenDigitsOrUnrelatedText() async throws {
        let fixture = PhotoSearchFixture()
        fixture.analyzer.state.withLock { $0.text = "Verification code 123456 " + String(repeating: "details ", count: 40) + "unrelated" }
        let result = try await fixture.search("--text", "verification")
        #expect(result.output.contains("Verification code [code hidden]"))
        #expect(!result.output.contains("123456"))
        #expect(!result.output.contains("unrelated"))
        let hidden = try await fixture.search("--text", "123456")
        #expect(hidden.output == "(none)\n")
        #expect(fixture.analyzer.snapshot.ids == ["p0"])
    }

    @Test func partialCoverageDistinguishesNoSearchFromNoMatches() async throws {
        let fixture = PhotoSearchFixture(count: 3, stepMs: 8000)
        let result = try await fixture.search("--subject", "cat", "--fields", "id")
        #expect(result.output == "id\np2\nNote: 1 of 3 photos searched so far. \(PhotoSearchCopy.lookThroughSheets)\n")
        let absent = try await PhotoSearchFixture(count: 3, stepMs: 8000).search("--subject", "dog")
        #expect(absent.output == "(no matches in the photos searched so far)\nNote: 1 of 3 photos searched so far. \(PhotoSearchCopy.lookThroughSheets)\n")
        let none = try await PhotoSearchFixture(count: 3, stepMs: 15000).search("--text", "sale")
        #expect(none.output == "Note: 0 of 3 photos searched so far. \(PhotoSearchCopy.lookThroughSheets)\n")
    }

    @Test func unavailablePreviewsAndTemporaryFailuresRetryWithoutCloudOrUnreadableNotes() async throws {
        for reason in [PhotoSkipReason.previewUnavailable, .temporaryFailure] {
            let fixture = PhotoSearchFixture()
            fixture.analyzer.state.withLock { $0.skip = reason }
            let first = try await fixture.search("--subject", "cat")
            #expect(first.output == "Note: 0 of 1 photos searched so far. \(PhotoSearchCopy.lookThroughSheets)\n")
            #expect(fixture.storage.findRow(id: "p0") == nil)
            fixture.analyzer.state.withLock { $0.skip = nil }
            let second = try await fixture.search("--subject", "cat", "--fields", "id")
            #expect(second.output == "id\np0\n")
            #expect(fixture.analyzer.snapshot.ids == ["p0", "p0"])
            #expect(fixture.analyzer.snapshot.background == [false, false])
        }
    }

    @Test func unreadablePhotosWaitForEditOrRevision() async throws {
        let fixture = PhotoSearchFixture()
        fixture.analyzer.state.withLock { $0.failed = true }
        for _ in 0..<2 {
            let result = try await fixture.search("--subject", "cat")
            #expect(result.output == "Note: 1 photo couldn't be read.\n")
        }
        #expect(fixture.analyzer.snapshot.ids.count == 1)
        fixture.library.state.withLock { $0.assets = [.init(id: "p0", takenAtMs: 1000, modifiedMs: 2)] }
        _ = try await fixture.search("--subject", "cat")
        fixture.analyzer.state.withLock {
            $0.revision = "2"
            $0.failed = false
        }
        let result = try await fixture.search("--subject", "cat", "--fields", "id")
        #expect(result.output == "id\np0\n")
        #expect(fixture.analyzer.snapshot.ids.count == 3)
    }

    @Test func changesAndExpiredTokensBothRemoveDeletedAndRefreshEditedPhotos() async throws {
        for expired in [false, true] {
            let fixture = PhotoSearchFixture(count: 2)
            await fixture.update()
            #expect(fixture.storage.isFullScanComplete())
            fixture.library.state.withLock {
                $0.assets = [.init(id: "p0", takenAtMs: 1000, modifiedMs: 2)]
                $0.batch = expired ? .tokenExpired(latestTokenData: Data([3]))
                    : .changes(.init(updatedIds: ["p0"], deletedIds: ["p1"]), latestTokenData: Data([3]))
            }
            fixture.analyzer.state.withLock { $0.text = "updated" }
            await fixture.update()
            #expect(fixture.library.snapshot.tokens == [Data([1])])
            #expect(fixture.library.snapshot.scans == (expired ? 2 : 1))
            #expect(fixture.storage.findRow(id: "p0")?.recognizedText == "updated")
            #expect(fixture.storage.findRow(id: "p1") == nil)
            #expect(fixture.storage.findChangeTokenData() == Data([3]))
        }
    }

    @Test func localSearchLeavesCloudTextPendingUntilUnconstrainedBackgroundWifi() async throws {
        let fixture = PhotoSearchFixture()
        fixture.analyzer.state.withLock { $0.cloud = true }
        let result = try await fixture.search("--text", "sale")
        #expect(result.output == "Note: 0 of 1 photos searched so far. \(PhotoSearchCopy.lookThroughSheets)\nNote: 1 photo is in iCloud and wasn't searched yet.\n")
        #expect(fixture.storage.findRow(id: "p0") == nil)
        await fixture.update(background: false)
        #expect(fixture.storage.findRow(id: "p0")?.labels?.first?.text == "Cat")
        #expect(fixture.storage.findRow(id: "p0")?.recognizedText == nil)
        #expect(fixture.storage.findRow(id: "p0")?.textRevision == "")
        #expect(fixture.storage.findRow(id: "p0")?.isUnreadable == false)
        for (wifi, constrained, expensive) in [(false, false, true), (true, true, false), (true, false, true), (true, false, false)] {
            fixture.network.state.withLock {
                $0 = PhotoNetworkState(isSatisfied: true, isWifi: wifi, isConstrained: constrained, isExpensive: expensive)
            }
            await fixture.update()
        }
        #expect(fixture.analyzer.snapshot.downloads == [false, false, false, false, false, true])
        #expect(fixture.storage.findRow(id: "p0")?.recognizedText == "sale today")
        #expect(fixture.storage.isFullScanComplete())
    }

    @Test func limitedSelectionChangesRemoveRowsEvenWithoutHistoryEvents() async throws {
        let fixture = PhotoSearchFixture(count: 2)
        fixture.library.state.withLock {
            $0.access = .limited
            $0.allowed = ["p1"]
        }
        await fixture.update()
        #expect(fixture.analyzer.snapshot.ids == ["p1"])
        let found = try await fixture.search("--text", "sale", "--fields", "id")
        #expect(found.output == "id\np1\n\(PhotosProvider.limitedNote)\n")
        fixture.library.state.withLock { $0.allowed = [] }
        await fixture.update()
        #expect(fixture.storage.findRow(id: "p1") == nil)
        let empty = try await fixture.search("--text", "sale")
        #expect(empty.output == PhotosProvider.limitedEmptyText + "\n")
        let emptyJson = try await fixture.search("--subject", "Dog", "--fields", "id", "--json")
        #expect(emptyJson.output == CommandRecord(["note": .string(PhotosProvider.limitedEmptyNote)]).toJsonLine() + "\n")
    }

    @Test func lockedIndexRetriesWithoutLosingDataAndDenialClearsIt() async throws {
        let fixture = PhotoSearchFixture()
        await fixture.update()
        fixture.storage.state.withLock { $0.locked = true }
        let result = try await fixture.search("--text", "sale")
        #expect(result.problem == .refused(Reasons.fail(
            .locked, "The phone is locked and the photo search index isn't available yet.", hint: "Try again after unlocking the phone."
        )))
        let retry = await fixture.update()
        #expect(retry == .workRemaining)
        #expect(fixture.storage.findRow(id: "p0") != nil)
        fixture.storage.state.withLock { $0.locked = false }
        fixture.library.state.withLock { $0.access = .restricted }
        await fixture.update()
        #expect(fixture.storage.findRow(id: "p0") == nil)
    }

    @Test func cancelledScanResumesWithoutAdvancingHistory() async throws {
        let fixture = PhotoSearchFixture(count: 2)
        let more = await fixture.index.indexInBackground(isBackground: true) { false }
        #expect(more == .workRemaining)
        #expect(fixture.analyzer.snapshot.ids.isEmpty)
        #expect(fixture.storage.findChangeTokenData() == nil)
        #expect(!fixture.storage.isFullScanComplete())
        let pending = await fixture.update()
        #expect(pending == .complete)
        #expect(fixture.analyzer.snapshot.ids == ["p1", "p0"])
        #expect(fixture.storage.isFullScanComplete())
    }

    @Test func editingDuringAnalysisDiscardsTheOldResult() async throws {
        let fixture = PhotoSearchFixture()
        fixture.analyzer.state.withLock {
            $0.onAnalyze = { [library = fixture.library] in
                library.state.withLock { $0.assets = [.init(id: "p0", takenAtMs: 1000, modifiedMs: 2)] }
            }
        }
        let result = try await fixture.search("--text", "sale")
        #expect(result.output == "Note: 0 of 1 photos searched so far. \(PhotoSearchCopy.lookThroughSheets)\n")
        #expect(fixture.storage.findRow(id: "p0") == nil)
    }

    @Test func outputFileOnlyContainsRequestedFieldsAndNotesStayInTheReply() async throws {
        let fixture = PhotoSearchFixture(count: 2)
        let files = MemoryOutputFiles()
        let provider = PhotoSearchProvider(index: fixture.index, library: fixture.library, environment: CapabilityFixture.buildEnvironment(files: files))
        let call = try IosCommandCall.parse(argv: [
            "photos", "search", "--subject", "cat", "--fields", "id,labels", "--json", "--limit", "1", "--out", "matches.jsonl"
        ])
        let result = await provider.runSearch(call, caller: CapabilityFixture.caller)
        #expect(files.find("out/matches.jsonl") == Data("{\"id\":\"p1\",\"labels\":[\"Cat\"]}\n".utf8))
        #expect(result.output.contains("Note: there are more. Use --limit for more than 1."))
    }
}
