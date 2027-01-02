import Foundation
import ReceptorCore
import ReceptorProtocol
import Testing
import UIKit
@testable import Receptor

@MainActor
struct CameraApprovalTests {
    @Test func cancellationReleasesTheTicketBeforeTheOldCallFinishes() async throws {
        let preview = CameraFixture().preview
        defer { preview.cancel() }
        let first = try #require(preview.reserve("c1"))
        preview.cancel()
        let next = try #require(preview.reserve("c1"))
        await preview.finish(first)
        #expect(preview.session.isPending(next))
        #expect(next.needsApproval)
        #expect(preview.reserve("c2") == nil)
    }

    @Test func decliningTheQuestionImmediatelyAllowsANewRequest() async throws {
        let fixture = try RequestFixture()
        defer { fixture.delete() }
        let preview = fixture.camera.preview
        var next: CameraSession.Ticket?
        let result = try await fixture.run("receptor cam photo") {
            let request = try #require(fixture.model.pendingAsk)
            fixture.model.declinePendingAsk(id: request.id)
            next = preview.reserve("c1", grant: fixture.grant)
            return false
        }
        #expect(result.reply.isError == true)
        let ticket = try #require(next)
        #expect(preview.session.isPending(ticket))
    }

    @Test func approvalAfterTheSessionEndsCannotStartTheCamera() async throws {
        let fixture = try RequestFixture()
        defer { fixture.delete() }
        let result = try await fixture.run("receptor cam photo") {
            fixture.camera.preview.cancel()
            return true
        }
        #expect(result.request != nil)
        #expect(result.reply.isError == true)
        #expect(fixture.camera.files.paths.isEmpty)
        #expect(await !fixture.camera.camera.isRunning())
        _ = try await fixture.askToRun("receptor cam photo")
    }

    @Test func anotherPhotoDuringTheCountdownIsBusy() async throws {
        let fixture = try RequestFixture()
        defer { fixture.delete() }
        let preview = fixture.camera.preview
        let first = Task { try await fixture.run("receptor cam photo") { true } }
        let limit = ContinuousClock.now + .seconds(5)
        while preview.secondsLeft == nil && ContinuousClock.now < limit { await Task.yield() }
        try #require(preview.secondsLeft != nil)
        let second = try await fixture.run("receptor cam photo --lens front") { false }
        #expect(second.request == nil)
        #expect(second.reply.isError == true)
        #expect(second.reply.structured?.objectValue?["output"]?.stringValue?.contains("The camera is in use.") == true)
        #expect(preview.secondsLeft != nil)
        #expect(try await first.value.reply.isError != true)
        #expect(fixture.camera.files.paths.count == 1)
    }

    @Test func anotherApprovalClosesTheCameraBeforeTheQuestionAppears() async throws {
        let fixture = try RequestFixture()
        defer { fixture.delete() }
        let initial = UIApplication.shared.isIdleTimerDisabled
        let first = try await fixture.run("receptor cam photo") { true }
        try #require(first.reply.isError != true)
        try #require(fixture.camera.preview.shot != nil)
        let other = try await fixture.run("receptor calendar add --title Meeting --start 2027-03-01T10:00 --end 2027-03-01T10:30") {
            #expect(fixture.camera.preview.shot == nil)
            #expect(UIApplication.shared.isIdleTimerDisabled == initial)
            return false
        }
        #expect(other.request != nil)
        _ = try await fixture.askToRun("receptor cam photo")
    }

    @Test func theWindowWaitsForTheAppToBecomeActiveAfterApproval() async throws {
        var checks = 0
        var opened = false
        let activity = AppActivity(readState: {
            checks += 1
            return checks == 1 ? .inactive : .active
        }, checkEvery: .milliseconds(1))
        let preview = CameraPreview(camera: FakePhotoCamera(), activity: activity, isPreviewing: { _ in true }) { _ in
            opened = checks >= 2
            return {}
        }
        defer { preview.cancel() }
        let ticket = try #require(preview.reserve("c1"))
        try await preview.open(CameraShot(id: "one", agentName: "Claude", lens: .back), for: ticket)
        #expect(opened)
    }

    @Test func signingOutOnTheDashboardEndsTheCamera() async throws {
        let fixture = try AgentCleanupTests.CleanupFixture()
        defer { fixture.delete() }
        let agent = fixture.saveAgent(id: "c1", clientId: "app")
        let ref = try #require(agent.hostedRef)
        let preview = CameraFixture().preview
        defer { preview.cancel() }
        fixture.model.cameraPreview = preview
        let ticket = try #require(preview.reserve(agent.id))
        try await preview.open(CameraShot(id: "one", agentName: agent.name, lens: .back), for: ticket)
        #expect(fixture.model.applyRemote(.signOut(ref)) == .applied)
        #expect(preview.shot == nil)
        #expect(preview.session.connectionId == nil)
        await preview.finish(ticket)
        #expect(preview.reserve(agent.id)?.needsApproval == true)
    }

    @Test func replacingTheGrantForTheSameAgentEndsPhotoAndViewAccess() async throws {
        let fixture = try AgentCleanupTests.CleanupFixture()
        defer { fixture.delete() }
        let client = try await fixture.signIn.registerClient()
        let agent = fixture.saveAgent(id: "c1", clientId: client)
        let pending = try await fixture.signIn.askToSignIn(client: client)
        #expect(await fixture.model.approveSignIn(id: pending.id, mode: .careful, abilities: [.camera]) == .proven)
        let preview = CameraFixture().preview
        defer { preview.cancel() }
        fixture.model.cameraPreview = preview
        let ticket = try #require(preview.reserve(agent.id))
        try await preview.open(CameraShot(id: "one", agentName: agent.name, lens: .back), for: ticket)
        let path = "out/a.jpg"
        try #require(preview.record(ticket, path: path, photo: .init(sizeBytes: 1, digest: Data([1]))))
        await preview.finish(ticket)
        try #require(preview.session.findPhoto(for: agent.id, path: path, at: .now) != nil)
        #expect(try await fixture.signIn.redeem(pending: pending, verifier: SignInFixture.verifier).status == 200)
        let replacement = try #require(fixture.model.oauthStore.findConnection(id: agent.id))
        #expect(replacement.grant != agent.grant)
        let limit = ContinuousClock.now + .seconds(2)
        while preview.shot != nil && ContinuousClock.now < limit { await Task.yield() }
        #expect(preview.shot == nil)
        #expect(preview.session.findPhoto(for: agent.id, path: path, at: .now) == nil)
        #expect(preview.reserve(agent.id)?.needsApproval == true)
    }
}
