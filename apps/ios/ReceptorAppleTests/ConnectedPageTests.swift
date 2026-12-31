import ReceptorCore
import Testing
@testable import Receptor

@MainActor
struct ConnectedPageTests {
    private static let result = SignInResult(
        connectionId: "c1", name: "Claude", app: .claude, abilities: [.calendar], question: nil
    )

    private func waitForPages(_ count: Int, in app: LaunchedApp) async throws {
        for _ in 0..<40 where app.shownPageCount != count {
            try await Task.sleep(for: .milliseconds(50))
        }
        try await Task.sleep(for: .seconds(1))
        #expect(app.shownPageCount == count)
    }

    @Test(arguments: [false, true]) func connectingWhileTheStepsAreOpenLeadsToTheConnectedPage(isOnComputer: Bool) async throws {
        let app = try LaunchedApp(state: .initial.with(hasFinishedWelcome: true))
        defer { app.close() }
        let owner = app.assembly.model
        owner.chooseAnotherApp()
        app.assembly.setup.change { $0.choosing(.app(.claude)) }
        if isOnComputer { app.assembly.setup.change { $0.choosing(.computer) } }
        try await waitForPages(1 + app.assembly.setup.pushedStops.count, in: app)

        owner.leaveSetup()
        owner.onSetupFinished?(Self.result)

        try await waitForPages(2, in: app)
        #expect(app.assembly.address.returnRoute == nil)
    }
}
