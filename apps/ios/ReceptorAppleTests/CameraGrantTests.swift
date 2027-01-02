import Foundation
import ReceptorCore
import ReceptorProtocol
import Testing
@testable import Receptor

@MainActor
struct CameraGrantTests {
    @Test func neitherGrantInheritsTheCameraWhileReplacementCleanupIsPending() async throws {
        let auth = try AgentCleanupTests.CleanupFixture()
        let requests = try RequestFixture()
        defer {
            requests.delete()
            auth.delete()
        }
        let client = try await auth.signIn.registerClient()
        let old = auth.saveAgent(id: "c1", clientId: client)
        let pending = try await auth.signIn.askToSignIn(client: client)
        try #require(await auth.model.approveSignIn(id: pending.id, mode: .askMeFirst, abilities: [.camera]) == .proven)
        let preview = requests.camera.preview
        preview.isCurrent = { id, grant in auth.model.oauthStore.findConnection(id: id)?.grant == grant }
        requests.grant = old.grant
        let first = try await requests.run("receptor cam photo --out out/a.jpg") { true }
        try #require(first.reply.isError != true)
        let files = requests.sharing.fixture
        try files.write("initial", at: "out/c1/a.jpg")
        let photo = try #require(requests.camera.files.find("out/a.jpg"))
        try photo.write(to: files.getUrl("out/c1/a.jpg"))
        let before = try await requests.view("out/a.jpg") { false }
        try #require(before.request == nil && before.reply.isError != true)
        try #require(try await auth.signIn.redeem(pending: pending, verifier: SignInFixture.verifier).status == 200)
        let new = try #require(auth.model.oauthStore.findConnection(id: old.id))
        try #require(new.grant != old.grant)
        try #require(preview.session.count == 1)
        var completed = 0
        var calls: [Task<ToolResult, Error>] = []
        for connection in [old, new] {
            let principal = Principal(connectionId: connection.id, clientId: client, clientName: "Claude", grant: connection.grant, execMode: .receptor)
            let context = ToolContext(principal: principal, clientName: "Claude", progress: { _ in })
            for tool in [McpToolName.exec, .view] {
                let args: [String: JsonValue] = tool == .exec ? ["cmd": .string("receptor cam photo")] : ["path": .string("out/a.jpg")]
                calls.append(Task {
                    defer { completed += 1 }
                    return try await requests.host.call(name: tool.rawValue, arguments: args, context: context)
                })
            }
        }
        var questions = 0
        while completed < calls.count {
            if let ask = requests.model.pendingAsk {
                questions += 1
                requests.model.declinePendingAsk(id: ask.id)
            }
            await Task.yield()
        }
        for (index, call) in calls.enumerated() {
            let reply = try await call.value
            #expect(reply.isError == true)
            if index < 2 {
                #expect(reply.structured?.objectValue?["output"]?.stringValue?.contains("Photo cancelled.") == true)
            }
        }
        #expect(questions > 0)
        #expect(requests.camera.files.paths == ["out/a.jpg"])
        requests.grant = new.grant
        _ = try await requests.askToView("out/a.jpg")
        _ = try await requests.askToRun("receptor cam photo")
    }
}
