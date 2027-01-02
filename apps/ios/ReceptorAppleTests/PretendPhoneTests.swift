import Foundation
import ReceptorCore
import ReceptorProtocol
import Testing
@testable import Receptor

@MainActor
struct PretendPhoneTests {
    private static let listed = 50
    private static let sheetPath = "out/sheet.jpg"
    private static let recorded = "services/relay/test/prompts/recorded/ios.json"
    private static let fresh = "apps/ios/.build/recorded/ios.json"

    @Test func thePretendPhonesAnswerInThisAppsOwnWords() async throws {
        var setups: [String] = []
        for setup in PretendSetup.all {
            setups.append("\"\(setup.name)\":[\n\(try await listAnswers(setup).joined(separator: ",\n"))\n]")
        }
        let help = try await listHelp().joined(separator: ",\n")
        let text = "{\"now\":\"\(PretendPhone.now)\",\"always\":[\n\(help)\n],\"setups\":{\n\(setups.joined(separator: ",\n"))\n}}\n"
        let root = (0..<4).reduce(URL(filePath: #filePath)) { url, _ in url.deletingLastPathComponent() }
        guard (try? String(contentsOf: root.appending(path: Self.recorded), encoding: .utf8)) != text else {
            return
        }
        let fresh = root.appending(path: Self.fresh)
        try FileManager.default.createDirectory(at: fresh.deletingLastPathComponent(), withIntermediateDirectories: true)
        try Data(text.utf8).write(to: fresh)
        Issue.record("The app's words changed. Copy \(Self.fresh) over \(Self.recorded).")
    }

    private func listHelp() async throws -> [String] {
        var help = PretendAnswers(PretendSetup.all[0])
        try await help.addText("help")
        for group in IosCommand.groups {
            try await help.addText("help", args: [group])
        }
        for command in IosCommand.allCases {
            try await help.addText(command.name, given: ["--help"], flags: ["help": true])
        }
        return help.lines
    }

    private func listAnswers(_ setup: PretendSetup) async throws -> [String] {
        var answers = PretendAnswers(setup)
        for topic in GuideTopic.allCases {
            try await answers.addText("skill", args: [topic.rawValue])
        }
        for command in ["skill", "perms", "status", "doctor", "audit list", "health types", "sensor list", "photos subjects"] {
            try await answers.addText(command)
        }
        try await addRequests(&answers)
        if setup.on.contains(.calendar) {
            try await addCalendar(&answers)
        }
        if setup.on.contains(.photos) {
            try await addPhotos(&answers)
        }
        if setup.on.contains(.motion) {
            try await addSteps(&answers)
        }
        for command in IosCommand.allCases {
            try await answers.addRefusal(command)
        }
        return answers.lines
    }

    private func addRequests(_ answers: inout PretendAnswers) async throws {
        try await answers.addText("perms request", given: [IosAbility.calendar.key], flags: ["why": false])
        for ability in IosAbility.allCases {
            let words = ["perms", "request", ability.key, "--why", "x", "--json"]
            let output = try await PretendPhone.run(words, setup: answers.setup)
            if output.exitCode == .ok {
                answers.add("perms request", args: [ability.key], fields: [.list("rows", [try output.getRow()])])
            } else {
                try await answers.addText("perms request", args: [ability.key], given: ["--why", "x"])
            }
        }
    }

    private func addCalendar(_ answers: inout PretendAnswers) async throws {
        try await answers.addText("calendar list")
        let event = CalendarEvent(
            id: "x", calendar: CalendarInfo(id: "home", title: "Home", source: "iCloud", isWritable: true), title: "x",
            timing: EventTiming(startMs: PretendPhone.nowMs, endMs: PretendPhone.nowMs, isAllDay: false, timeZoneId: "GMT"),
            location: "x", notes: "x", url: nil, repeats: RepeatRule(unit: .week, interval: 1, rule: ""),
            occurrenceMs: PretendPhone.nowMs, isDetached: false, guestCount: 1, modifiedMs: nil
        )
        let words = ["calendar", "events"]
        let events = PretendPhone.Contents(events: Array(repeating: event, count: Self.listed + 1))
        let row = try await PretendPhone.run(words + ["--json"], setup: answers.setup, contents: events).getRow()
        let busy = try await PretendPhone.run(words, setup: answers.setup, contents: events)
        let empty = try await PretendPhone.run(words, setup: answers.setup)
        let names = ["id", "calendar", "title", "start", "end", "all_day", "tz", "repeats", "occurrence", "guests", "location", "notes"]
        answers.add("calendar events", flags: ["calendar": false], fields: [
            .text("rows", "events"), .text("since", "0d"), .text("until", "7d"),
            PretendAnswers.Field(key: "limit", json: String(Self.listed)),
            try PretendAnswers.buildTemplate(row, naming: names),
            .text("text", empty.body),
            .list("notes", busy.notes.map(Self.toNote)),
        ])
    }

    private func addPhotos(_ answers: inout PretendAnswers) async throws {
        for option in ["subject", "text"] {
            try await answers.addText("photos search", given: ["--\(option)", "Cat"], flags: [option: true])
        }
        let library = PretendPhone.Contents(photoCount: Self.listed + 1)
        for hasSheet in [true, false] {
            let words = ["photos", "search"] + (hasSheet ? ["--sheet", Self.sheetPath] : [])
            let row = try await PretendPhone.run(words + ["--json"], setup: answers.setup, contents: library).getRow()
            let found = try await PretendPhone.run(words, setup: answers.setup, contents: library)
            let empty = try await PretendPhone.run(words, setup: answers.setup)
            answers.add("photos search", flags: hasSheet ? ["sheet": true] : [:], fields: [
                .text("rows", "photos"), PretendAnswers.Field(key: "limit", json: String(Self.listed)),
                try PretendAnswers.buildTemplate(row, naming: ["id", "time", "number"]),
                .text("text", empty.body),
                .list("notes", empty.notes.filter { !found.notes.contains($0) }.map { PretendAnswers.buildNote($0, shown: PretendAnswers.Shown.none) }
                    + found.notes.map { empty.notes.contains($0) ? PretendAnswers.buildNote($0) : Self.toNote($0) }),
            ])
        }
        for words in [["photos", "sheet", "p0", "p1"], ["photos", "get", "p0"]] {
            let output = try await PretendPhone.run(words + ["--json"], setup: answers.setup, contents: library)
            let row = try output.getRow().replacing("p0.jpg", with: "{id}.jpg")
            answers.add(words.prefix(2).joined(separator: " "), fields: [
                .text("rows", "picture"),
                try PretendAnswers.buildTemplate(row, naming: ["id", "photos"], fixed: ["size_bytes": String(PretendAnswers.pictureBytes)]),
            ])
        }
    }

    private func addSteps(_ answers: inout PretendAnswers) async throws {
        let words = ["sensor", "read", SensorType.pedometer.rawValue]
        let week = PretendPhone.Contents(steps: Dictionary(uniqueKeysWithValues: (12...17).map { ("2026-06-\($0)", 9_000) }))
        let row = try await PretendPhone.run(words + ["--days", "7", "--json"], setup: answers.setup, contents: week).getRow()
        let enough = try await PretendPhone.run(words + ["--days", "7"], setup: answers.setup, contents: week)
        let empty = try await PretendPhone.run(words + ["--days", "7"], setup: answers.setup)
        let few = empty.notes.filter { !enough.notes.contains($0) }
        answers.add("sensor read", args: [words[2]], flags: ["days": true], fields: [
            .text("rows", "steps"), .text("until", "1d"),
            try PretendAnswers.buildTemplate(row, naming: ["date"], fixed: ["steps": "\"{value}\""]),
            .text("text", empty.body),
            .list("notes", enough.notes.map { PretendAnswers.buildNote($0) }
                + few.flatMap { [PretendAnswers.buildNote($0, shown: .fewDays), PretendAnswers.buildNote($0, shown: PretendAnswers.Shown.none)] }),
        ])
        let today = try await PretendPhone.run(words + ["--json"], setup: answers.setup).getRow()
        answers.add("sensor read", args: [words[2]], fields: [
            .text("rows", "steps"), .text("since", "0d"),
            try PretendAnswers.buildTemplate(today, naming: [], fixed: ["values": "[\"{value}\",0,0,0]"]),
        ])
    }

    private static func toNote(_ note: String) -> String {
        if note == ListLimit.buildMoreNote(shown: listed) {
            return PretendAnswers.buildNote(note.replacing("than \(listed)", with: "than {limit}"), shown: .more)
        }
        if note == ContactSheetLayout.truncatedNote {
            return PretendAnswers.buildNote(note, shown: .pastSheet)
        }
        return PretendAnswers.buildNote(note.replacing(sheetPath, with: "{path}"), shown: .some)
    }
}
