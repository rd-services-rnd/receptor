import ReceptorCore
import ReceptorProtocol
import Testing
@testable import Receptor

@MainActor
struct CameraRequestTests {
    private static let line = "receptor cam photo --lens front --out out/desk.jpg --why receipt"

    @Test func theRequestNamesTheAgentAndTheLensAndEndsBeforeTheCall() async throws {
        let fixture = try RequestFixture()
        defer { fixture.delete() }

        let request = try await fixture.askToRun(Self.line)

        #expect(request.title == "Claude wants to take a photo with the front camera")
        #expect(request.commandLine == Self.line)
        #expect(request.expiresAtMs == SharedFilesFixture.nowMs + CallDeadline.callMs - 8_000)
        #expect(fixture.camera.files.paths.isEmpty)
        #expect(fixture.camera.preview.shot == nil)
    }

    @Test func anApprovedPhotoIsSavedAndActivityHoldsOnlyTheLens() async throws {
        let fixture = try RequestFixture()
        defer { fixture.delete() }

        let (_, reply) = try await fixture.run(Self.line) { true }

        #expect(reply.isError != true)
        #expect(fixture.camera.files.paths == ["out/desk.jpg"])
        #expect(fixture.listAuditDetails() == ["front", "Claude: receptor cam photo"])
        let titles = fixture.model.activity.map { ActivityLine.build($0, agentName: "Claude").title }
        #expect(titles == ["Took a photo", "Allowed Claude to take a photo"])
    }

    @Test func aWrongLensOrFolderIsRefusedWithoutAsking() async throws {
        let fixture = try RequestFixture()
        defer { fixture.delete() }

        for line in ["receptor cam photo --lens side", "receptor cam photo extra"] {
            let (request, reply) = try await fixture.run(line) { false }
            #expect(request == nil)
            #expect(reply.isError == true)
        }
    }
}
