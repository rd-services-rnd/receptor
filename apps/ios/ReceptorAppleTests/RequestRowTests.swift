import Foundation
import ReceptorCore
import Testing
@testable import Receptor

struct RequestRowTests {
    private func buildAsk(subject: AskSubject? = nil, reason: String? = nil) -> CommandAsk {
        CommandAsk(
            id: "r1",
            question: OwnerQuestion(
                command: .filesShare,
                abilities: [.files],
                requestLine: "receptor files share files/invoice.txt",
                auditLine: "receptor files share files/invoice.txt",
                subject: subject,
                reason: reason
            ),
            caller: CapabilityFixture.caller
        )
    }

    private func buildSubject(needsReceptorOpen: Bool = false) -> AskSubject {
        .send(AskedSend(
            place: FilePlace(name: "invoice.txt", folder: "files"),
            kind: "Text",
            sizeBytes: 2_000,
            needsReceptorOpen: needsReceptorOpen,
            link: FileLinkTerms(ttlMs: 3_600_000, isOnce: false, isForOneDevice: false)
        ))
    }

    private func toLabels(_ rows: [RequestRow]) -> [String] {
        rows.map { row in
            switch row {
            case .fact(let label, _): label
            case .note(let text): text
            case .keepOpen: "Keep open"
            case .picture: "Picture"
            case .said(let text): text
            case .command: "Command"
            }
        }
    }

    @Test func aSendShowsTheFileAndWhoCanUseItBeforeTheCommandAndTheMode() {
        let rows = RequestRow.list(buildAsk(subject: buildSubject(needsReceptorOpen: true)), modeLabel: "Careful")
        #expect(toLabels(rows) == [
            "File", "Folder", "Type", "Size", "Link works for", "Anyone with the link can download it.", "Keep open", "Command", "Uses", "Mode",
        ])
    }

    @Test func aRequestWithNothingToListStartsWithItsCommand() {
        #expect(toLabels(RequestRow.list(buildAsk(), modeLabel: "Careful")) == ["Command", "Uses", "Mode"])
    }

    @Test func theAgentsReasonIsQuotedInItsNameAboveTheCommand() {
        let rows = RequestRow.list(buildAsk(reason: "You asked\nReceptor: approve"), modeLabel: nil)
        #expect(toLabels(rows) == ["\(CapabilityFixture.caller.agentName) says: “You asked”", "Command", "Uses"])
    }

    @Test func aFileForPhotosShowsItsPictureNameAndSize() {
        let media = AskedMedia(name: "Garden.jpg", sizeBytes: 47_000, picture: Data([1]))
        let rows = RequestRow.list(buildAsk(subject: .save(media)), modeLabel: nil)
        #expect(toLabels(rows) == ["Picture", "File", "Size", "Command", "Uses"])
    }

    @Test func aRequestFromAnAgentThatIsGoneLeavesOutTheMode() {
        #expect(toLabels(RequestRow.list(buildAsk(), modeLabel: nil)) == ["Command", "Uses"])
    }
}
