import Foundation
import ReceptorProtocol
import Testing
@testable import ReceptorCore

struct PhotoSubjectsTests {
    let subjects = ["Red fox", "Fox terrier", "Foxglove", "Blue bird"]

    @Test func allWholeWordsMatchInAnyOrder() throws {
        #expect(PhotoSubjects.normalizeWords(" CAFÉ/東京_42...") == ["café", "東京", "42"])
        #expect(PhotoSubjects.normalizeWords("water_body") == ["water", "body"])
        let words = try PhotoSubjects.requireKnown("FOX", knownSubjects: subjects)
        #expect(words == ["fox"])
        #expect(PhotoSubjects.matchesLabel("Red fox", queryWords: words))
        #expect(PhotoSubjects.matchesLabel("Fox terrier", queryWords: words))
        #expect(!PhotoSubjects.matchesLabel("Foxglove", queryWords: words))
        #expect(try PhotoSubjects.requireKnown("fox-RED", knownSubjects: subjects) == ["fox", "red"])
        for query in [[], ["fox", "red"], ["fo"]] {
            #expect(!PhotoSubjects.matchesLabel("Fox", queryWords: query))
        }
    }

    @Test func unknownSubjectsSuggestKnownLabels() {
        for query in ["-", " "] {
            #expect(throws: UsageError("--subject needs a word")) {
                try PhotoSubjects.requireKnown(query, knownSubjects: subjects)
            }
        }
        #expect(throws: UsageError("Unknown subject 'owl'. Run 'receptor photos subjects' to see all.")) {
            try PhotoSubjects.requireKnown(" owl ", knownSubjects: [])
        }
        let known = ["Hat", "Cat", "Wild bet", "Wombat", "Battery", "Bird", "Cat"]
        let expected = ["Battery", "Wombat", "Cat", "Hat", "Wild bet"]
        #expect(PhotoSubjects.suggestClosest("bat", knownSubjects: known) == expected)
        #expect(PhotoSubjects.suggestClosest("BAT", knownSubjects: Array(known.reversed()), maxCount: 3) == Array(expected.prefix(3)))
        #expect(PhotoSubjects.suggestClosest("bat", knownSubjects: known, maxCount: 0).isEmpty)
        #expect(PhotoSubjects.suggestClosest("foz", knownSubjects: subjects, maxCount: 1) == ["Red fox"])
        #expect(PhotoSubjects.listSortedDistinct(["Dog", "Cat", "Dog"]) == ["Cat", "Dog"])
    }

    @Test func distinctLabelsMeetConfidenceInOrder() {
        let labels = [
            PhotoLabel(text: "Fox", confidence: 0.3), PhotoLabel(text: "Fox terrier", confidence: 0.8),
            PhotoLabel(text: "Fox", confidence: 0.8), PhotoLabel(text: "Red fox", confidence: 0.29),
            PhotoLabel(text: "Foxglove", confidence: 1), PhotoLabel(text: "Arctic fox", confidence: 0.3)
        ]
        #expect(PhotoSubjects.listMatchingLabels(labels, queryWords: ["fox"]) == ["Fox", "Fox terrier", "Arctic fox"])
        #expect(PhotoSubjects.listMatchingLabels(labels, queryWords: ["red"], minConfidence: 0.2) == ["Red fox"])
    }

    @Test func onlyDisabledRequestedSwitchesRefuse() throws {
        let off = PhotoSearchSettings()
        let text = off.with(.text, isOn: true)
        let subject = off.with(.subject, isOn: true)
        let both = subject.with(.text, isOn: true)
        #expect(!off.isAnyOn)
        #expect(text.isAnyOn && text.isOn(.text))
        #expect(!text.isOn(.subject))
        #expect(both.allows(text))
        #expect(!text.allows(subject))
        #expect(text.toStatusLine() == "photo subject search: off, photo text search: on")
        #expect(text.findRefusal(needsSubject: false, needsText: true, ownerName: "Owner") == nil)
        #expect(both.dateOnlyNote() == nil)
        let middle = " off on this phone, so these are filtered by date only. "
            + "To see what's in recent ones, look through numbered sheets with --sheet. To search all of them, the owner can turn "
        for (settings, problem, action) in [
            (off, "subject and text search are", "search"), (text, "subject search is", "subject search"),
            (subject, "text search is", "text search")
        ] {
            let failure = try #require(settings.findRefusal(needsSubject: true, needsText: true, ownerName: "Owner"))
            #expect(failure.refusal == .abilityOff)
            #expect(failure.message == "Photo \(problem) off on this phone.")
            #expect(failure.hint == "\(PhotoSearchCopy.lookThroughSheets) To search all of them, Owner can turn photo \(action) on in Receptor.")
            #expect(settings.dateOnlyNote() == "Note: \(problem)\(middle)\(action) on in Receptor.")
            #expect(settings.dateOnlyNote(hasAlbum: true) == "Note: \(problem) off on this phone, so these are filtered by date and album only. "
                + "To see what's in recent ones, look through numbered sheets with --sheet. To search all of them, the owner can turn \(action) on in Receptor.")
        }
    }

    @Test func pendingDeletionAccumulatesUntilClearSupersedesBothSwitches() {
        let none = PhotoPendingDeletion.none
        #expect(none.isEmpty)
        let subject = none.adding(.subject)
        #expect(!subject.isEmpty)
        #expect(subject.adding(.subject) == subject)
        let both = subject.adding(.text)
        #expect(both.switches == [.subject, .text])
        #expect(!both.clearAll)
        let all = both.addingClearAll()
        #expect(all.clearAll)
        #expect(!all.isEmpty)
        #expect(all.switches.isEmpty)
        #expect(all.adding(.text) == all)
    }

    @Test func versionOneKeepsPendingDeletionAndReadsOlderSettings() throws {
        let legacy = Data(#"{"version":1,"content":{"settings":{"isSubjectOn":false,"isTextOn":true}}}"#.utf8)
        let settings = PhotoSearchSettings(isTextOn: true)
        let original = try VersionedFile.parse(legacy, as: PhotoSearchSettingsFile.self)
        #expect(original.settings == settings)
        #expect(original.pendingDeletion == .none)
        #expect(PhotoSearchSettingsFile.currentVersion == 1)
        for pending in [PhotoPendingDeletion.none.adding(.subject), .none.addingClearAll()] {
            let file = PhotoSearchSettingsFile(settings: settings, pendingDeletion: pending)
            let data = try VersionedFile.build(file)
            #expect(try VersionedFile.parse(data, as: PhotoSearchSettingsFile.self) == file)
        }
    }

    @Test func settingsRoundTripAndCopyReflectsRebuilding() throws {
        let file = PhotoSearchSettingsFile(settings: .init(isTextOn: true))
        let data = try VersionedFile.build(file)
        #expect(try VersionedFile.parse(data, as: PhotoSearchSettingsFile.self) == file)
        #expect(PhotoSearchSettingsFile.empty.settings == PhotoSearchSettings())
        #expect(PhotoSearchSwitch.subject.ownerLabel == "Search photos by subject")
        #expect(PhotoSearchSwitch.text.ownerLabel == "Search text in photos")
        #expect(PhotoSearchCopy.switchesFooter(isPad: false) == "Your iPhone does this itself, without sending your photos to Apple or Receptor. Agents get results only for photos they can already see.")
        #expect(PhotoSearchCopy.switchesFooter(isPad: true) == "Your iPad does this itself, without sending your photos to Apple or Receptor. Agents get results only for photos they can already see.")
        #expect(PhotoSearchCopy.usedSummary("1 MB") == "1 MB used")
        let base = "Deletes 1 MB of saved search data."
        #expect(PhotoSearchCopy.clearConfirmBody(formattedSize: "1 MB", isAnyOn: false) == base)
        #expect(PhotoSearchCopy.clearConfirmBody(formattedSize: "1 MB", isAnyOn: true)
            == base + " Receptor builds it again while photo search is on.")
        #expect(GuideTopic.basics.text.contains("`receptor photos subjects` lists the subject labels. If a subject finds nothing, try a broader one."))
    }
}
