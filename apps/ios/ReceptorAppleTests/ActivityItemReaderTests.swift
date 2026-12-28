import Foundation
import ReceptorCore
import Testing
@testable import Receptor

struct ActivityItemReaderTests {
    private func build(
        _ fixture: FileRootsFixture,
        photo: PhotoOriginal = .missing,
        access: IosAccess = .granted,
        reminders: [ReminderItem] = []
    ) -> ActivityItemReader {
        ActivityItemReader(
            roots: fixture.roots,
            photos: FixedOriginals(answer: photo, access: FakeAccess(access)),
            contacts: FakeContactsSource(access: FakeAccess(access), cards: [ContactsProviderTests.sam]),
            buildCalendar: { FakeCalendarSource(access: FakeAccess(access), events: [CalendarProviderTests.dinner]) },
            buildReminders: { FakeRemindersSource(items: reminders) },
            time: ItemTimeText(zone: .gmt, locale: Locale(identifier: "en_AU"))
        )
    }

    private func read(_ reader: ActivityItemReader, _ item: ActivityItem) async -> ActivityItemReading {
        await reader.read(item, connectionId: "c1", agentName: "Claude")
    }

    private func getFacts(_ reading: ActivityItemReading) throws -> ActivityItemFacts {
        guard case .openable(let facts) = reading else {
            Issue.record("The item can't be opened: \(reading)")
            throw CancellationError()
        }
        return facts
    }

    @Test func aFileShowsItsNameKindSizeAndFolder() async throws {
        let fixture = try FileRootsFixture()
        defer { fixture.delete() }
        try fixture.write("hello", at: "out/c1/notes.pdf")

        let facts = try getFacts(await read(build(fixture), .file(path: "out/notes.pdf", version: FileVersion(sizeBytes: 5, modifiedMs: nil))))

        #expect(facts.title == "notes.pdf")
        #expect(facts.detail.hasPrefix("PDF · "))
        #expect(facts.detail.hasSuffix(" · Claude’s folder"))
        #expect(facts.note == nil)
        #expect(!ActivityItemReading.openable(facts).isSharedVersionGone)
        #expect(facts.picture == nil)
        #expect(facts.opening == .file(path: "out/notes.pdf"))
    }

    @Test func aFileThatChangedSaysSo() async throws {
        let fixture = try FileRootsFixture()
        defer { fixture.delete() }
        try fixture.write("hello again", at: "files/notes.txt")

        let facts = try getFacts(await read(build(fixture), .file(path: "files/notes.txt", version: FileVersion(sizeBytes: 5, modifiedMs: nil))))

        #expect(facts.note == ActivityFileFacts.changedNote)
        #expect(ActivityItemReading.openable(facts).isSharedVersionGone)
    }

    @Test func aFileThatIsGoneKeepsItsName() async throws {
        let fixture = try FileRootsFixture()
        defer { fixture.delete() }

        #expect(await read(build(fixture), .file(path: "files/gone.pdf", version: nil)) == .missing(name: "gone.pdf"))
    }

    @Test func aFileOpensFromItsOwnAgentsFolderOnly() async throws {
        let fixture = try FileRootsFixture()
        defer { fixture.delete() }
        try fixture.write("hello", at: "out/c1/notes.txt")
        let reader = build(fixture)

        let opened = try #require(await reader.openPreview(.file(path: "out/notes.txt"), connectionId: "c1"))

        #expect(try String(contentsOf: opened.url, encoding: .utf8) == "hello")
        #expect(await reader.openPreview(.file(path: "out/notes.txt"), connectionId: "c2") == nil)
        #expect(await reader.openPreview(.file(path: "out/gone.txt"), connectionId: "c1") == nil)
    }

    @Test func aHealthFileIsNeverOpened() async throws {
        let fixture = try FileRootsFixture()
        defer { fixture.delete() }
        try fixture.write("steps", at: "out/c1/health/steps.csv")
        let reader = build(fixture)

        let reading = await read(reader, .file(path: "out/health/steps.csv", version: nil))

        if case .openable = reading {
            Issue.record("A health file was opened")
        }
        #expect(await reader.openPreview(.file(path: "out/health/steps.csv"), connectionId: "c1") == nil)
    }

    @Test func aPictureComesWithThePhoto() async throws {
        let fixture = try FileRootsFixture()
        defer { fixture.delete() }
        try fixture.write(TestImages.buildPng(width: 32, height: 18), at: "files/IMG_1.png")
        let original = PhotoOriginal.ready(fixture.root.appending(path: "files/IMG_1.png"))

        let facts = try getFacts(await read(build(fixture, photo: original), .photo(id: "p1", copyPath: nil)))

        #expect(facts.title == "IMG_1.png")
        #expect(facts.detail.hasSuffix(" · Photos"))
        #expect(facts.picture != nil)
        #expect(facts.opening == .photo(id: "p1"))
    }

    @Test func aPhotoReceptorMayNotReadOpensTheAgentsCopy() async throws {
        let fixture = try FileRootsFixture()
        defer { fixture.delete() }
        try fixture.write(TestImages.buildPng(width: 32, height: 18), at: "out/c1/demo.png")

        let facts = try getFacts(await read(build(fixture, access: .denied), .photo(id: "p1", copyPath: "out/demo.png")))

        #expect(facts.opening == .file(path: "out/demo.png"))
    }

    @Test func aPhotoWithNoCopySaysWhyItCannotOpen() async throws {
        let fixture = try FileRootsFixture()
        defer { fixture.delete() }
        let photo = ActivityItem.photo(id: "p1", copyPath: nil)

        #expect(await read(build(fixture, access: .denied), photo) == .accessOff(.photos))
        #expect(await read(build(fixture, access: .limited), photo) == .notChosen(.photos))
        #expect(await read(build(fixture), photo) == .missing(name: nil))
        #expect(await read(build(fixture, photo: .downloading(percent: 4)), photo) == .downloading)
        #expect(await read(build(fixture, photo: .failed), photo) == .unreadable(name: nil))
    }

    @Test func aContactShowsItsName() async throws {
        let fixture = try FileRootsFixture()
        defer { fixture.delete() }

        let facts = try getFacts(await read(build(fixture), .contact(id: "A1")))

        #expect(facts.title == "Sam Lee")
        #expect(facts.opening == .contact(id: "A1"))
        #expect(await read(build(fixture), .contact(id: "gone")) == .missing(name: nil))
        #expect(await read(build(fixture, access: .denied), .contact(id: "A1")) == .accessOff(.contacts))
    }

    @Test func anEventShowsItsTitleAndStart() async throws {
        let fixture = try FileRootsFixture()
        defer { fixture.delete() }

        let facts = try getFacts(await read(build(fixture), .event(id: "E1", startMs: nil)))

        #expect(facts.title == "Dinner")
        #expect(facts.detail.contains("14 Dec 2025"))
        #expect(facts.opening == .event(.single(id: "E1")))
        #expect(await read(build(fixture, access: .denied), .event(id: "E1", startMs: nil)) == .accessOff(.calendar))
    }

    @Test func aReminderShowsItsDetailsInsideReceptor() async throws {
        let fixture = try FileRootsFixture()
        defer { fixture.delete() }
        let reader = build(fixture, reminders: [RemindersProviderTests.item("Milk", due: .none)])

        #expect(await read(reader, .reminder(id: "Milk")) == .facts([
            .fact(label: "Reminder", value: "Milk"),
            .fact(label: "List", value: "Shopping"),
        ]))
        #expect(await read(reader, .reminder(id: "gone")) == .missing(name: nil))
    }
}
