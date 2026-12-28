import Foundation
import Testing
@testable import ReceptorCore

@Suite("Health changes") struct HealthChangesTests {
    private let store = FakeHealthEntryStore()
    private let owners = FakeHealthOwnerStore()

    private func prepare(_ argv: [String], stdin: String? = nil, as connection: String = "one") async throws -> PreparedChange<HealthChangeResult> {
        let changes = HealthChanges(
            store: store,
            owners: owners,
            time: HealthFixtures.times(),
            text: ItemTimeText(zone: HealthFixtures.melbourne, locale: Locale(identifier: "en_AU")),
            connectionId: connection,
            ownerName: HealthFixtures.ownerName
        )
        return try await changes.prepare(try IosCommandCall.parse(argv: ["health"] + argv, stdin: stdin))
    }

    @discardableResult
    private func commit(_ argv: [String], stdin: String? = nil, as connection: String = "one") async throws -> HealthChangeResult {
        try await prepare(argv, stdin: stdin, as: connection).commit()
    }

    private static let weight = ["write", "weight", "--id", "w1", "--kg", "82.4", "--time", "2026-12-22T07:30"]

    @Test("A new entry shows its exact value, unit and time, and nothing is saved before approval")
    func preview() async throws {
        let change = try await prepare(Self.weight)
        #expect(change.preview.kind == .add)
        #expect(change.preview.item == "weight")
        #expect(change.preview.rows.first == .fact(label: "Weight", value: "82.4 kg"))
        guard case .fact("When", let when) = change.preview.rows.last else {
            Issue.record("no time")
            return
        }
        #expect(when.contains("22"))
        #expect(when.contains("7:30"))
        #expect(store.saveCount == 0)
        #expect(owners.owners == .none)
        #expect(try await change.commit() == .written(type: .weight, ids: ["w1"], note: nil))
        #expect(store.entries.values.map(\.body) == [.weight(kg: 82.4)])
    }

    @Test("Food shows every nutrient that will be saved")
    func nutrition() async throws {
        let change = try await prepare(["write", "nutrition", "--id", "n1", "--title", "Porridge", "--kcal", "350", "--protein", "12.5", "--carbs", "60", "--fat", "7"])
        #expect(change.preview.rows.prefix(5) == [
            .fact(label: "Food", value: "Porridge"),
            .fact(label: "Energy", value: "350 kcal"),
            .fact(label: "Protein", value: "12.5 g"),
            .fact(label: "Carbohydrate", value: "60 g"),
            .fact(label: "Fat", value: "7 g"),
        ])
        #expect(change.preview.rows.count == 7)
    }

    @Test("Several workouts show each title on one line and all of their notes")
    func workoutNotes() async throws {
        let notes = String(repeating: "n", count: ChangeText.notesLimit)
        let line = { (id: String) in
            #"{"id":"\#(id)","kind":"running","time":"2026-12-22T07:00","minutes":30,"title":"A\u2800B","notes":"\#(notes)"}"#
        }
        let change = try await prepare(["write", "exercise", "--from", "-"], stdin: line("a") + "\n" + line("b"))
        #expect(change.preview.rows.count == 2)
        for case .fact(_, let value) in change.preview.rows {
            #expect(value.contains("Title: A⟨U+2800⟩B\n"))
            #expect(value.hasSuffix("Notes: \(notes)"))
        }
    }

    @Test("Writing an ID again updates that entry and shows the old and new value")
    func update() async throws {
        try await commit(Self.weight)
        let change = try await prepare(["write", "weight", "--id", "w1", "--kg", "81.9", "--time", "2026-12-22T07:30"])
        #expect(change.preview.kind == .edit)
        #expect(change.preview.rows.first == .change(label: "Weight", before: "82.4 kg", after: "81.9 kg"))
        #expect(change.preview.rows.count == 2)
        _ = try await change.commit()
        #expect(store.entries.count == 1)
        let same = try #require(await #expect(throws: CommandFailure.self) {
            try await prepare(["write", "weight", "--id", "w1", "--kg", "81.9", "--time", "2026-12-22T07:30"])
        })
        #expect(same.message == "Apple Health already has those values. Nothing was done.")
    }

    @Test("An edit shows what the entry is, then what changes, then the rest")
    func updateOrder() async throws {
        let old = ["write", "exercise", "--id", "e1", "--time", "2026-12-22T07:30", "--minutes", "30", "--title", "Park"]
        try await commit(old)
        let change = try await prepare(old.dropLast() + ["River"])
        #expect(change.preview.rows.map(\.label) == ["Workout", "Title", "Start", "End"])
        let longer = try await prepare(["write", "exercise", "--id", "e1", "--time", "2026-12-22T07:30", "--minutes", "45", "--title", "Park"])
        #expect(longer.preview.rows.map(\.label) == ["Workout", "End", "Title", "Start"])
    }

    @Test("A workout saved as the phone locks is a success that says when it appears")
    func savedUntilUnlock() async throws {
        store.saveState = .savedUntilUnlock
        let result = try await commit(["write", "exercise", "--id", "e1", "--time", "2026-12-22T07:30", "--minutes", "30"])
        #expect(result == .written(type: .exercise, ids: ["e1"], note: HealthSaveNote.waitsForUnlock))
    }

    @Test("A failed clean-up after a save is still a success, and the reply says so")
    func failedCleanUp() async throws {
        store.canRemoveOlder = false
        #expect(try await commit(Self.weight) == .written(type: .weight, ids: ["w1"], note: nil))
        #expect(store.cleanedKeys.isEmpty)

        let update = ["write", "weight", "--id", "w1", "--kg", "81.9", "--time", "2026-12-22T07:30"]
        #expect(try await commit(update) == .written(type: .weight, ids: ["w1"], note: HealthSaveNote.oldMayRemain))
        #expect(store.cleanedKeys == [[HealthOwners.buildKey(.weight, id: "w1")]])
        #expect(store.entries.values.map(\.body) == [.weight(kg: 81.9)])
    }

    @Test("A batch shows every entry, numbered")
    func batch() async throws {
        let lines = """
        {"id":"a","kg":82.9,"time":"2026-12-20T07:10"}

        {"id":"b","kg":"82","time":"2026-12-21T07:10"}
        """
        let change = try await prepare(["write", "weight", "--from", "-"], stdin: lines)
        #expect(change.preview.item == "weight, 2 entries")
        #expect(change.preview.count == 2)
        #expect(change.preview.rows.count == 2)
        guard case .fact("2. Weight", let second) = change.preview.rows[1] else {
            Issue.record("no second entry")
            return
        }
        #expect(second.hasPrefix("Weight: 82 kg\nWhen: "))
        #expect(try await change.commit() == .written(type: .weight, ids: ["a", "b"], note: nil))
    }

    @Test("A batch too long to show is refused")
    func longBatch() async throws {
        let lines = (0...20).map { #"{"id":"\#($0)","kg":80}"# }.joined(separator: "\n")
        await #expect(throws: UsageError("at most 20 records in one call, so the owner can see every one before approving")) {
            try await prepare(["write", "weight", "--from", "-"], stdin: lines)
        }
    }

    @Test("Implausible, future and unclear values are refused", arguments: [
        (["weight", "--id", "x", "--kg", "820"], "kg must be between 20 and 400, got 820"),
        (["weight", "--id", "x", "--kg", "nan"], "kg needs a number with at most 3 decimal places, got 'nan'"),
        (["weight", "--id", "x", "--kg", "-5"], "kg needs a number with at most 3 decimal places, got '-5'"),
        (["weight", "--id", "x"], "weight needs kg"),
        (["weight", "--kg", "80"], "an id is required, so that sending the same record twice updates it instead of adding a copy"),
        (["weight", "--id", "x", "--kg", "80", "--percent", "20"], "the record type weight doesn't take percent; it takes time, kg"),
        (["weight", "--id", "x", "--kg", "80", "--time", "2026-12-23T07:30"], "time is in the future; Apple Health entries must have happened already"),
        (["weight", "--id", "x", "--kg", "80", "--time", "2026-12-21"], "time needs a time as well as a date, e.g. 2026-10-14T09:30"),
        (["body_fat", "--id", "x", "--percent", "81"], "percent must be between 1 and 80, got 81"),
        (["exercise", "--id", "x"], "the end is in the future; give the time it started and its minutes or end"),
        (["exercise", "--id", "x", "--time", "2d", "--minutes", "1441"], "an entry can last at most 24 hours"),
        (["exercise", "--id", "x", "--time", "2d", "--minutes", "9223372036854775807"], "an entry can last at most 24 hours"),
        (["exercise", "--id", "x", "--time", "1960-01-01T00:00", "--minutes", "9223372036854775807"], "an entry can last at most 24 hours"),
        (["exercise", "--id", "x", "--time", "2d", "--minutes", "153722867280912"], "an entry can last at most 24 hours"),
        (["exercise", "--id", "x", "--time", "2h", "--end", "3h"], "the end must be after the start"),
        (["exercise", "--id", "x", "--time", "2h", "--kind", "golf"], "unknown kind 'golf'; use strength, weightlifting, walking, running, cycling, swimming, hiit, yoga, other"),
        (["nutrition", "--id", "x", "--title", "Tea"], "nutrition needs at least one of kcal, protein, carbs, fat"),
        (["steps", "--id", "x"], "can't write 'steps'; writable types: exercise, weight, body_fat, nutrition"),
        (["weight", "--from", "file.jsonl"], "--from takes - (stdin); use: --from - <<'EOF'"),
        (["weight", "--from", "-"], "no records to write"),
    ])
    func refusals(argv: [String], message: String) async throws {
        await #expect(throws: UsageError(message)) { try await prepare(["write"] + argv) }
        #expect(store.saveCount == 0)
    }

    @Test("A bad line in a batch is named", arguments: [
        (#"{"id":"a","kg":80}\#n[1]"#, "line 2 isn't a JSON object"),
        (#"{"id":"a","kg":80}\#n{"id":"b","kg":8}"#, "item 2: kg must be between 20 and 400, got 8"),
        (#"{"id":"a","kg":80}\#n{"id":"a","kg":81}"#, "two records have the same id"),
        (#"{"id":"a","kg":true}"#, "line 1: kg needs text or a number"),
    ])
    func badLines(lines: String, message: String) async throws {
        await #expect(throws: UsageError(message)) { try await prepare(["write", "weight", "--from", "-"], stdin: lines) }
    }

    @Test("Another connection's ID can't be updated or deleted")
    func foreignId() async throws {
        try await commit(Self.weight)
        let write = try #require(await #expect(throws: CommandFailure.self) { try await prepare(Self.weight, as: "two") })
        #expect(write.refusal == .notFound)
        #expect(write.message == "That health record ID is unavailable. Choose a different ID.")
        let delete = try #require(await #expect(throws: CommandFailure.self) {
            try await prepare(["delete", "weight", "--id", "w1"], as: "two")
        })
        #expect(delete.message == "0 entries match; nothing deleted.")
        #expect(store.entries.count == 1)
    }

    @Test("An entry Receptor saved without a known owner stays untouched")
    func unknownOwner() async throws {
        try await commit(Self.weight)
        owners.owners = .none
        await #expect(throws: CommandFailure.self) { try await prepare(Self.weight) }
        await #expect(throws: CommandFailure.self) { try await prepare(["delete", "weight", "--since", "30d"]) }
    }

    @Test("Deleting by date takes only this connection's entries, shows them and can't be undone")
    func deleteByDate() async throws {
        try await commit(Self.weight)
        try await commit(["write", "weight", "--id", "other", "--kg", "70", "--time", "2026-12-22T08:00"], as: "two")
        try await commit(["write", "weight", "--id", "old", "--kg", "83", "--time", "2026-12-20T08:00"])
        let change = try await prepare(["delete", "weight", "--since", "2026-12-22", "--until", "2026-12-22"])
        #expect(change.preview.kind == .delete)
        #expect(change.preview.rows.first == .fact(label: "Weight", value: "82.4 kg"))
        #expect(change.preview.band == ChangePreview.undoneBand)
        #expect(change.items == [ChangedItem(noun: "entry in Apple Health", id: HealthOwners.buildKey(.weight, id: "w1"))])
        #expect(try await change.commit() == .deleted(count: 1))
        #expect(store.deletedKeys == [HealthOwners.buildKey(.weight, id: "w1")])
        #expect(owners.owners.findOwner(HealthOwners.buildKey(.weight, id: "w1")) == nil)
        #expect(owners.owners.findOwner(HealthOwners.buildKey(.weight, id: "old")) == "one")
    }

    @Test("Deleting needs an ID or a start")
    func deleteUsage() async throws {
        await #expect(throws: UsageError("give --id (repeatable) or --since and --until")) { try await prepare(["delete", "weight"]) }
    }

    @Test("An entry that changed while the owner was asked is left alone")
    func changedWhileAsked() async throws {
        try await commit(Self.weight)
        let change = try await prepare(["delete", "weight", "--id", "w1"])
        let key = HealthOwners.buildKey(.weight, id: "w1")
        store.entries[key] = HealthEntry(body: .weight(kg: 60), startMs: 0, endMs: 0)
        await #expect(throws: CommandFailure.self) { try await change.commit() }
        #expect(store.deletedKeys.isEmpty)
    }

    @Test("While locked a new entry can still be asked about, and an update or delete says locked")
    func locked() async throws {
        store.failure = .locked
        let change = try await prepare(Self.weight)
        let saving = try #require(await #expect(throws: CommandFailure.self) { try await change.commit() })
        #expect(saving.refusal == .locked)
        #expect(owners.owners == .none)
        store.failure = nil
        _ = try await change.commit()
        store.failure = .locked
        for argv in [Self.weight, ["delete", "weight", "--id", "w1"]] {
            let refusal = try #require(await #expect(throws: CommandFailure.self) { try await prepare(argv) })
            #expect(refusal.refusal == .locked)
        }
    }

    @Test("Without permission to add, the owner isn't asked")
    func denied() async throws {
        store.canSave = false
        let refusal = try #require(await #expect(throws: CommandFailure.self) { try await prepare(Self.weight) })
        #expect(refusal.refusal == .unavailable)
    }

    @Test("The ownership record holds no ID, value or time")
    func ownersHoldNothingPrivate() async throws {
        try await commit(["write", "weight", "--id", "weight-82.4", "--kg", "82.4", "--time", "2026-12-22T07:30"])
        let text = String(decoding: try JSONEncoder().encode(owners.owners), as: UTF8.self)
        #expect(!text.contains("82.4"))
        #expect(!text.contains("weight"))
        #expect(!text.contains("2026"))
        #expect(owners.owners.removing(connectionIds: ["one"]) == .none)
    }

    @Test("The audit line and item hold no value", arguments: [
        (["write", "weight", "--kg", "82"], "receptor health write weight"),
        (["write", "82kg", "--kg", "82"], "receptor health write"),
        (["delete", "weight", "--id", "weight-82"], "receptor health delete weight"),
        (["read", "weight", "--out", "out/health/weight-82.tsv"], "receptor health read weight"),
        (["types"], "receptor health types"),
    ])
    func auditLine(argv: [String], expected: String) throws {
        let call = try IosCommandCall.parse(argv: ["health"] + argv)
        #expect(HealthAuditLine.build(call, line: "receptor health " + argv.joined(separator: " ")) == expected)
        let other = try IosCommandCall.parse(argv: ["contacts", "search", "Sam"])
        #expect(HealthAuditLine.build(other, line: "receptor contacts search Sam") == "receptor contacts search Sam")
    }
}
