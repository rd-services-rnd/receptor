import Foundation
import Testing
@testable import ReceptorCore

private final class RecordedFailures: @unchecked Sendable {
    private let lock = NSLock()
    private var entries: [String] = []

    func record(_ message: String) {
        lock.withLock {
            entries.append(message)
        }
    }

    func all() -> [String] {
        lock.withLock {
            entries
        }
    }
}

@Suite("Gateway routes, enrolment, sign-in and network tracker")
struct GatewayEnrolmentAndRoutesTests {
    private let requestId = "0123456789abcdef0123456789abcdef"

    @Test("Refusal builds 503 plain text frames")
    func refusalBuilds503Frames() throws {
        let frames = GatewayRefusal.buildFrames(id: requestId)
        #expect(frames.count == 3)
        guard case .text(let headText) = frames[0],
              case .text(let chunkText) = frames[1],
              case .text(let endText) = frames[2] else {
            Issue.record("Expected text frames")
            return
        }
        let head = try JsonValue.parseData(Data(headText.utf8))
        let chunk = try JsonValue.parseData(Data(chunkText.utf8))
        let end = try JsonValue.parseData(Data(endText.utf8))
        #expect(head["status"]?.intValue == 503)
        #expect(head["headers"]?["content-type"]?.stringValue == "text/plain")
        #expect(chunk["data"]?.stringValue == GatewayRefusal.unavailableText)
        #expect(end["t"]?.stringValue == "end")
    }

    @Test("GatewayPath and FileLinkPath match valid routes and reject invalid ones")
    func gatewayAndFileLinkPaths() {
        #expect(GatewayPath.find(method: "POST", path: "/mcp") == .mcp)
        #expect(GatewayPath.find(method: "GET", path: "/mcp") == nil)
        #expect(GatewayPath.find(method: "GET", path: "/health") == .health)

        #expect(FileLinkPath.find(method: "GET", path: "/f/aB3_-x/photo.jpg") == FileLinkMatch(route: .download, token: "aB3_-x", name: "photo.jpg"))
        #expect(FileLinkPath.find(method: "GET", path: "/f/aB3_-x") == FileLinkMatch(route: .download, token: "aB3_-x", name: nil))
        #expect(FileLinkPath.find(method: "GET", path: "/f/aB3_-x/") == FileLinkMatch(route: .download, token: "aB3_-x", name: nil))
        #expect(FileLinkPath.find(method: "GET", path: "/u/tok") == FileLinkMatch(route: .uploadPage, token: "tok", name: nil))
        #expect(FileLinkPath.find(method: "GET", path: "/u/tok/name.txt") == nil)
        #expect(FileLinkPath.find(method: "POST", path: "/u/tok") == FileLinkMatch(route: .uploadPost, token: "tok", name: nil))
        #expect(FileLinkPath.find(method: "PUT", path: "/u/tok/a.bin") == FileLinkMatch(route: .uploadPut, token: "tok", name: "a.bin"))

        #expect(FileLinkPath.find(method: "PUT", path: "/u/tok/a%20b.txt")?.name == "a b.txt")
        #expect(FileLinkPath.find(method: "PUT", path: "/u/tok/a%2Fb")?.name == "a/b")
        #expect(FileLinkPath.find(method: "PUT", path: "/u/tok/%E9%9B%AA.txt")?.name == "雪.txt")
        #expect(FileLinkPath.find(method: "PUT", path: "/u/tok/a+b.txt")?.name == "a+b.txt")

        #expect(FileLinkPath.find(method: "GET", path: "/f/tok/50%off.pdf") == FileLinkMatch(route: .download, token: "tok", name: nil))
        #expect(FileLinkPath.find(method: "PUT", path: "/u/tok/%zz") == FileLinkMatch(route: .uploadPut, token: "tok", name: nil))
        #expect(FileLinkPath.find(method: "GET", path: "/f/%zz/name.txt") == nil)

        for (method, path) in [
            ("GET", "/f/"), ("GET", "/f"), ("GET", "/f/a.b"), ("GET", "/f/a%20b"),
            ("GET", "/f/tok/name/more"), ("PUT", "/u/tok/name/more"), ("GET", "/x/tok"),
            ("GET", "f/tok"), ("GET", "/mcp"), ("POST", "/f/tok/a.txt"),
            ("PUT", "/f/tok"), ("DELETE", "/u/tok"),
        ] {
            #expect(FileLinkPath.find(method: method, path: path) == nil)
        }
    }

    @Test("HostedGiveUp parses reports, asks and decides outcomes")
    func hostedGiveUpLifecycle() {
        let req = "AbCdEfGhIjKlMnOpQrSt_-"
        let report = HostedGiveUpReport.parseStored("1000 done \(req)")
        #expect(report == HostedGiveUpReport(atMs: 1000, request: req, result: .done))
        #expect(report?.toStored() == "1000 done \(req)")
        #expect(HostedGiveUpReport.parseStored("1000 failed")?.request == nil)
        #expect(HostedGiveUpReport.parseStored("1000 done bad") == nil)

        let ask = HostedGiveUpAsk.parse("\(req) 900")
        #expect(ask == HostedGiveUpAsk(request: req, atMs: 900))
        #expect(ask?.toStored() == "\(req) 900")
        #expect(HostedGiveUpDecision.isPending(ask: ask, nowMs: 900 + HostedGiveUpDecision.pendingLimitMs - 1))
        #expect(!HostedGiveUpDecision.isPending(ask: ask, nowMs: 900 + HostedGiveUpDecision.pendingLimitMs))

        #expect(HostedGiveUpDecision.decide(report: report, ask: ask, seenAtMs: 1000) == .unchanged)
        #expect(HostedGiveUpDecision.decide(report: report, ask: ask, seenAtMs: nil) == .ownerGaveUp(atMs: 1000))
        #expect(HostedGiveUpDecision.decide(report: report, ask: nil, seenAtMs: nil) == .givenUpWithoutOwner(atMs: 1000))
        let failedReport = HostedGiveUpReport(atMs: 2000, request: req, result: .failed)
        #expect(HostedGiveUpDecision.decide(report: failedReport, ask: ask, seenAtMs: nil) == .ownerGiveUpFailed(atMs: 2000))
        #expect(HostedGiveUpDecision.decide(report: failedReport, ask: nil, seenAtMs: nil) == .seen(atMs: 2000))
    }

    @Test("NetworkChangeTracker tracks availability, loss and validation transitions")
    func networkChangeTrackerTransitions() {
        let tracker = NetworkChangeTracker()
        #expect(tracker.onAvailable(handle: 10) == .retry)
        #expect(tracker.onAvailable(handle: 10) == .none)
        #expect(tracker.onAvailable(handle: 20) == .reconnect)
        #expect(tracker.onLost(handle: 10) == .none)
        #expect(tracker.onAvailable(handle: 20) == .none)
        #expect(tracker.onLost(handle: 20) == .none)
        #expect(tracker.onAvailable(handle: 20) == .reconnect)

        let capTracker = NetworkChangeTracker()
        #expect(capTracker.onAvailable(handle: 10) == .retry)
        #expect(capTracker.onCapabilitiesChanged(handle: 10, isNowValidated: false) == .none)
        #expect(capTracker.onCapabilitiesChanged(handle: 10, isNowValidated: true) == .retry)
        #expect(capTracker.onCapabilitiesChanged(handle: 10, isNowValidated: true) == .none)
        #expect(capTracker.onCapabilitiesChanged(handle: 10, isNowValidated: false) == .none)
        #expect(capTracker.onCapabilitiesChanged(handle: 10, isNowValidated: true) == .retry)
        #expect(capTracker.onCapabilitiesChanged(handle: 20, isNowValidated: true) == .reconnect)
        #expect(capTracker.onAvailable(handle: 20) == .none)
    }

    @Test("HostedEnrolmentReply, EnrolledPhone and GatewaySignIn match Kotlin")
    func enrolmentAndSignIn() throws {
        let verifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"
        let grantText = "user_owner1.\(String(repeating: "c", count: 64))"
        let signatureText = String(repeating: "A", count: 85) + "Q"
        #expect(GatewaySignIn.buildChallenge(verifier: verifier) == "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM")
        let started = try GatewaySignIn.start(verifier: verifier, nowMs: 1_000_000)
        #expect(GatewaySignIn.buildSignInUrl(gatewayBase: "https://mcp.example.test/", started: started)
            == "https://mcp.example.test/enrol?challenge=E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM&joinsAgents=true")
        #expect(started.isCurrent(at: 1_000_000 + GatewaySignIn.signInWindowMs - 1))
        #expect(!started.isCurrent(at: 1_000_000 + GatewaySignIn.signInWindowMs))

        let link = "app.receptor.broker://enrol?enrolGrant=\(grantText)&account=a%2Bb%40example.com&signature=\(signatureText)"
        let parsedLink = try #require(GatewaySignIn.parseAppAddress(link))
        #expect(parsedLink.grant.value == grantText)
        #expect(parsedLink.account.value == "a+b@example.com")
        #expect(GatewaySignIn.parseAppAddress("app.receptor.broker://enrol?grant=\(grantText)&account=owner%40example.com&signature=\(signatureText)") == nil)
        #expect(GatewaySignIn.parseAppAddress(link + "&enrolGrant=\(grantText)") == nil)
        #expect(GatewaySignIn.isAppAddress("app.receptor.broker://enrol?enrolGrant=a b"))
        #expect(GatewaySignIn.parseAppAddress("app.receptor.broker://enrol?enrolGrant=a b") == nil)

        let grant = try #require(GatewayGrant.find(grantText))
        let account = try #require(GatewayAccount.find("owner@example.com"))
        let confirming = GatewaySignIn.Confirming(grant: grant, verifier: verifier, account: account, receivedAtMs: 1_000_000)
        let states: [GatewaySignIn] = [.none, .started(started), .confirming(confirming), .granted(confirming.toGranted())]
        for state in states {
            let log = RecordedFailures()
            #expect(GatewaySignIn.parseStored(state.toStored(), recordFailure: log.record) == state)
            #expect(log.all().isEmpty)
        }

        let earlier = GatewaySignIn.confirming(confirming).toStored().replacingOccurrences(of: "receivedAtMs", with: "startedAtMs")
        #expect(GatewaySignIn.parseStored(earlier, recordFailure: { _ in }) == .confirming(confirming))

        let pass = HostedEnrolPass.ofSignIn(.granted(confirming.toGranted()))
        #expect(pass.toEnrolFields()?["kind"] == .string("gateway"))
        #expect(HostedEnrolPass.ofSignIn(.none) == .none)

        let enrolment = try HostedEnrolmentReply.parse(
            status: 200,
            text: "{\"id\":\"0123456789ab\",\"secret\":\"\(String(repeating: "a", count: 64))\",\"host\":\"0123456789ab.example.test\"}",
            control: "relay.example.test"
        )
        #expect(enrolment.id == "0123456789ab")
        #expect(throws: HostedEnrolmentError.signInRefused) {
            try HostedEnrolmentReply.parse(status: 403, text: "{\"error\":\"sign_in_again\"}", control: "relay.example.test")
        }
        #expect(throws: HostedEnrolmentError.failed(ownerText: HostedEnrolmentReply.notAcceptedText)) {
            try HostedEnrolmentReply.parse(status: 403, text: "{\"error\":\"forbidden\"}", control: "relay.example.test")
        }
        #expect(throws: HostedEnrolmentError.failed(ownerText: HostedEnrolmentReply.notSetUpText)) {
            try HostedEnrolmentReply.parse(status: 500, text: "", control: "relay.example.test")
        }

        let enrolledLog = RecordedFailures()
        #expect(EnrolledPhone.parse(id: "0123456789ab", recordFailure: enrolledLog.record) == .known(try RelayPhoneId.parse("0123456789ab")))
        #expect(EnrolledPhone.parse(id: "bad", recordFailure: enrolledLog.record) == .unreadable)
        #expect(enrolledLog.all() == ["Hosted enrolment id unreadable"])
    }
}
