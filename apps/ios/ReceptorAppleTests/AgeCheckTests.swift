import Foundation
import ReceptorCore
import ReceptorProtocol
import Testing
@testable import Receptor

@MainActor
struct AgeCheckTests {
    private let keychain = KeychainStore(service: "app.receptor.ios.tests.\(UUID().uuidString)")

    @Test func onlyAnUnambiguousRangeDecides() {
        #expect(AgeCheck.Decision.from(lower: nil, upper: 17) == .underAge)
        #expect(AgeCheck.Decision.from(lower: 18, upper: nil) == .adult)
        #expect(AgeCheck.Decision.from(lower: 16, upper: 18) == .unknown)
        #expect(AgeCheck.Decision.from(lower: nil, upper: nil) == .unknown)
    }

    @Test func outsideTheRegionThereIsNoQuestion() async throws {
        let age = AgeCheck(keychain: keychain)
        await age.check(isRequired: { false }) { _ in
            Issue.record("Unexpected age question")
            return .unknown
        }
        #expect(!age.isBlocked)
        #expect(try keychain.find(.ageDecision) == nil)
    }

    @Test func noAnswerDoesNotAskAgainUntilAnotherLaunch() async throws {
        var gates: [Int] = []
        for _ in 0..<2 {
            let age = AgeCheck(keychain: keychain)
            for _ in 0..<2 {
                await age.check(isRequired: { true }) { gate in
                    gates.append(gate)
                    return .unknown
                }
                age.enterBackground()
            }
            #expect(!age.isBlocked)
        }
        #expect(gates == [18, 18])
        #expect(try keychain.find(.ageDecision) == nil)
    }

    @Test func errorsAllowUseAndLeaveNoDecision() async throws {
        for failsBeforeQuestion in [false, true] {
            let age = AgeCheck(keychain: keychain)
            await age.check(isRequired: {
                if failsBeforeQuestion { throw CancellationError() }
                return true
            }) { _ in throw CancellationError() }
            age.enterBackground()
            await age.check(isRequired: { true }) { _ in
                Issue.record("Asked again after a failed check")
                return .unknown
            }
            #expect(!age.isBlocked)
            #expect(try keychain.find(.ageDecision) == nil)
        }
    }

    @Test func adultRequestsContinueWhileAppleChecksAgain() async throws {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        let age = AgeCheck(keychain: keychain)
        let app = AppAssembly(folder: temporary.folder, providers: [], age: age)
        await age.check(isRequired: { true }) { _ in .adult }
        age.enterBackground()
        var status: Int?
        await age.check(isRequired: { true }) { _ in
            let request = PhoneHttpRequest(method: "GET", path: "/health")
            let response = await app.router.handle(request, base: "https://example.org")
            status = response.status
            return .adult
        }
        #expect(status == 200)
    }

    @Test func anApprovalOpeningDuringEligibilityPreventsTheSheet() async {
        let age = AgeCheck(keychain: keychain)
        var busy = false
        await age.check(canPresent: { !busy }, isRequired: {
            busy = true
            return true
        }) { _ in
            Issue.record("Covered an approval")
            return .underAge
        }
        #expect(!age.isBlocked)
    }

    @Test func aLaterAdultAnswerClearsTheBlockAndAnotherAccountIsChecked() async throws {
        await AgeCheck(keychain: keychain).check(isRequired: { true }) { _ in .underAge }
        let next = AgeCheck(keychain: keychain)
        #expect(next.isBlocked)
        await next.check(isRequired: { true }) { _ in .adult }
        #expect(!next.isBlocked)
        #expect(try keychain.find(.ageDecision) == nil)
        next.enterBackground()
        await next.check(isRequired: { true }) { _ in .underAge }
        #expect(next.isBlocked)
        let reopened = AgeCheck(keychain: keychain)
        await reopened.check(isRequired: { true }) { _ in .adult }
        #expect(!reopened.isBlocked)
        let another = AgeCheck(keychain: keychain)
        await another.check(isRequired: { true }) { _ in .underAge }
        #expect(another.isBlocked)
        try keychain.delete(.ageDecision)
    }

    @Test func aBlockEndsWaitingRequestsAndIgnoresNotificationTaps() async throws {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        let age = AgeCheck(keychain: keychain)
        let app = AppAssembly(folder: temporary.folder, providers: [], age: age)
        let request = CommandAsk(
            id: "waiting",
            question: OwnerQuestion(command: .contactsSearch, abilities: [.contacts], requestLine: "search", auditLine: "search"),
            caller: CommandCaller(connectionId: "one", agentName: "Test", deadline: CallDeadline(arrivedAtMs: SystemClock().nowMs()))
        )
        let answer = Task { await app.model.ask(request) }
        while app.model.pendingAsk == nil { await Task.yield() }
        await age.check(canPresent: { !app.openAccess.isBusy }, isRequired: { true }) { _ in
            Issue.record("Covered a waiting request")
            return .underAge
        }
        #expect(app.model.pendingAsk?.id == request.id)
        await age.check(isRequired: { true }) { _ in .underAge }
        #expect(app.model.pendingAsk == nil)
        app.model.declinePendingAsk(id: request.id)
        #expect(await answer.value == .declined)
        #expect(await app.model.approvePendingAsk(id: request.id) == .notProven(.failed))
        app.requestNotifier.handleTap(threadId: FileNotice.requestThreadId, id: "file")
        app.requestNotifier.handleTap(threadId: PermissionNotice.threadId, id: "permission")
        #expect(app.sharedFiles.shownRequestId == nil)
        #expect(app.permissionRequests.shownRequestId == nil)
        try keychain.delete(.ageDecision)
    }

    @Test func aStoredUnderAgeDecisionStopsPushAndAgentCallsBeforeAnyQuestion() async throws {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        await AgeCheck(keychain: keychain).check(isRequired: { true }) { _ in .underAge }
        let app = AppAssembly(folder: temporary.folder, providers: [], age: AgeCheck(keychain: keychain))
        let payload = PushWake.toPayload(["wake": "w1", "wakeKind": "background"])
        let result = await app.wake.handlePush(payload)
        #expect(result == .noData)
        #expect(app.wake.address == nil)
        let request = PhoneHttpRequest(method: "POST", path: "/mcp")
        let response = await app.router.handle(request, base: "https://example.org")
        #expect(response.status == PhoneHttpRouter.notFoundStatus)
        try keychain.delete(.ageDecision)
    }
}
