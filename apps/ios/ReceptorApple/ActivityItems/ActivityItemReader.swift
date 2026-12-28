import EventKit
import Foundation
import ReceptorCore

struct ActivityItemReader: Sendable {
    private static let contactDetail = "Opens the contact here"
    private static let noName = "No name"
    private static let untitledEvent = "Untitled event"

    let roots: AppFileRoots
    let photos: any PhotoOriginals
    let contacts: any ContactsSource
    let buildCalendar: @Sendable () -> any CalendarSource
    let buildReminders: @Sendable () -> any RemindersSource
    let time: ItemTimeText

    static func buildDefault(sharing: FileSharingAssembly) -> ActivityItemReader {
        ActivityItemReader(
            roots: sharing.roots,
            photos: sharing.files.originals,
            contacts: SystemContactsSource(),
            buildCalendar: { SystemCalendarSource(store: EKEventStore()) },
            buildReminders: { SystemRemindersSource(store: EKEventStore()) },
            time: ItemTimeText(zone: .autoupdatingCurrent, locale: .autoupdatingCurrent)
        )
    }

    @concurrent
    func read(_ item: ActivityItem, connectionId: String, agentName: String) async -> ActivityItemReading {
        switch item {
        case .file(let path, let version):
            readFile(path, recorded: version, connectionId: connectionId, agentName: agentName)
        case .photo(let id, let copyPath):
            await readPhoto(id: id, copyPath: copyPath, connectionId: connectionId, agentName: agentName)
        case .contact(let id):
            readContact(id: id)
        case .event(let id, let startMs):
            readEvent(startMs.map { .occurrence(id: id, startMs: $0) } ?? .single(id: id))
        case .reminder(let id):
            readReminder(id: id)
        }
    }

    @concurrent
    func openPreview(_ opening: ActivityItemOpening, connectionId: String) async -> ActivityPreview? {
        switch opening {
        case .file(let path):
            openFile(path, connectionId: connectionId)
        case .photo(let id):
            if case .ready(let url) = await photos.prepare(id: id) {
                ActivityPreview(url: url, access: nil)
            } else {
                nil
            }
        case .contact, .event:
            nil
        }
    }

    private func readFile(_ path: String, recorded: FileVersion?, connectionId: String, agentName: String) -> ActivityItemReading {
        let place = ActivityFilePlace.build(path: path, agentName: agentName)
        do {
            let location = try getFile(path, connectionId: connectionId)
            defer { location.endAccess() }
            return try location.read { url in
                .openable(try ActivityFileFacts.build(url, place: place, recorded: recorded, opening: .file(path: path)))
            }
        } catch {
            AppLog.record(.activityFileUnreadable)
            return switch (error as? CommandFailure)?.refusal {
            case .notFound: .missing(name: place.name)
            case .unavailable: .downloading
            default: .unreadable(name: place.name)
            }
        }
    }

    private func openFile(_ path: String, connectionId: String) -> ActivityPreview? {
        do {
            let location = try getFile(path, connectionId: connectionId)
            return ActivityPreview(url: location.url, access: location.access)
        } catch {
            AppLog.record(.activityFileUnreadable)
            return nil
        }
    }

    private func getFile(_ path: String, connectionId: String) throws -> AppFileLocation {
        let location = try roots.scopedRoots(to: connectionId).getLocation(path)
        do {
            try roots.healthFiles?.requireNoHealth(at: location.url)
        } catch {
            location.endAccess()
            throw error
        }
        return location
    }

    private func readPhoto(id: String, copyPath: String?, connectionId: String, agentName: String) async -> ActivityItemReading {
        let access = photos.findAccess()
        let original = access.canRead ? await readOriginal(id: id) : .accessOff(.photos)
        if case .openable = original {
            return original
        }
        if original == .downloading {
            return original
        }
        if let copyPath {
            let copy = readFile(copyPath, recorded: nil, connectionId: connectionId, agentName: agentName)
            if case .openable = copy {
                return copy
            }
        }
        return original == .missing(name: nil) && access == .limited ? .notChosen(.photos) : original
    }

    private func readOriginal(id: String) async -> ActivityItemReading {
        switch await photos.prepare(id: id) {
        case .ready(let url):
            do {
                let place = ActivityFilePlace(name: ShownText.clean(url.lastPathComponent), folder: LinkedFiles.photosFolder)
                return .openable(try ActivityFileFacts.build(url, place: place, recorded: nil, opening: .photo(id: id)))
            } catch {
                AppLog.record(.activityFileUnreadable)
                return .unreadable(name: nil)
            }
        case .downloading: return .downloading
        case .missing: return .missing(name: nil)
        case .failed: return .unreadable(name: nil)
        }
    }

    private func readContact(id: String) -> ActivityItemReading {
        let access = contacts.findAccess()
        guard access.canRead else {
            return .accessOff(.contacts)
        }
        do {
            guard let contact = try contacts.findContact(id: id) else {
                return access == .limited ? .notChosen(.contacts) : .missing(name: nil)
            }
            return .openable(ActivityItemFacts(
                symbolName: "person",
                title: contact.name.isEmpty ? Self.noName : RequestText.toVisibleLine(contact.name),
                detail: Self.contactDetail,
                opening: .contact(id: id)
            ))
        } catch {
            AppLog.record(.activityContactUnreadable)
            return .unreadable(name: nil)
        }
    }

    private func readEvent(_ target: EventTarget) -> ActivityItemReading {
        let calendar = buildCalendar()
        guard calendar.findAccess().canRead else {
            return .accessOff(.calendar)
        }
        guard let event = calendar.findEvent(target) else {
            return .missing(name: nil)
        }
        return .openable(ActivityItemFacts(
            symbolName: "calendar",
            title: event.title.isEmpty ? Self.untitledEvent : RequestText.toVisibleLine(event.title),
            detail: EventChanges(store: calendar, time: time).buildStart(event),
            opening: .event(target)
        ))
    }

    private func readReminder(id: String) -> ActivityItemReading {
        let reminders = buildReminders()
        guard reminders.findAccess().canRead else {
            return .accessOff(.reminders)
        }
        guard let reminder = reminders.findReminder(id: id) else {
            return .missing(name: nil)
        }
        return .facts(ReminderChanges(store: reminders, time: time).listFacts(reminder))
    }
}
