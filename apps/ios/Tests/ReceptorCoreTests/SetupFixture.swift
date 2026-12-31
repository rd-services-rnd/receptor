@testable import ReceptorCore

enum SetupFixture {
    static let url = "https://gw.example.org/mcp"
    static let nowMs: Int64 = 1_798_600_000_000
    static let linked = HostedAddressProgress.ready(url: url, isLinked: true, problem: nil)
    static let signedOut = HostedAddressProgress.signedOut(refusal: nil)
    static let progresses: [HostedAddressProgress] = [
        signedOut,
        .signedOut(refusal: .tookTooLong),
        .gettingAddress,
        .failed(message: "No answer"),
        .ready(url: url, isLinked: false, problem: nil),
        .ready(url: url, isLinked: true, problem: "No network"),
        linked,
    ]
    static let first = SetupAttempt.firstLaunch.showing(SetupQuestion.all.first)
    static let asked = first.choosing(.pickedQuestion)
    static let claude = asked.choosing(.app(.claude))

    static let request = SetupRequest.open(id: "p1", app: .claude, name: "Claude")

    static let attempts: [SetupAttempt] = {
        let questions = [first, first.openingFromHome()]
        let answered = questions.flatMap { [$0.choosing(.helpMeChoose), $0.choosing(.pickedQuestion)] } + [.home]
        let withApp = answered.flatMap { attempt in ConnectApp.allCases.map { attempt.choosing(.app($0)) } }
        let reconnecting = ConnectApp.allCases.map { SetupAttempt.reconnect(agentId: "a", app: $0) }
        let ways = withApp.flatMap { attempt in
            [
                attempt.choosing(.computer), attempt.choosing(.alreadyAdded), attempt.choosing(.firstTime),
                attempt.choosing(.replacePhone), attempt.choosing(.computer).choosing(.alreadyAdded),
            ]
        }
        return questions + questions.map { $0.choosing(.signInFirst) } + answered + withApp + reconnecting
            + ways + reconnecting.map { $0.choosing(.firstTime) }
    }()

    static let everything: [SetupFacts] = attempts.flatMap(listFacts)

    static func listFacts(for attempt: SetupAttempt) -> [SetupFacts] {
        progresses.flatMap { progress in
            [false, true].flatMap { isPaused in
                [false, true].flatMap { isSharingAllowed in
                    [false, true].map { areNoticesUndecided in
                        build(
                            attempt, progress, isPaused: isPaused,
                            isSharingAllowed: isSharingAllowed, areNoticesUndecided: areNoticesUndecided
                        )
                    }
                }
            }
        }
    }

    static func build(
        _ attempt: SetupAttempt,
        _ progress: HostedAddressProgress = linked,
        isPaused: Bool = false,
        isSharingAllowed: Bool = true,
        areNoticesUndecided: Bool = false
    ) -> SetupFacts {
        SetupFacts(
            attempt: attempt, progress: progress, isPaused: isPaused,
            isSharingAllowed: isSharingAllowed, areNoticesUndecided: areNoticesUndecided
        )
    }

    static func buildApproval(connectionId: String = "c1", grant: String = "g1") -> SetupRequest.Approval {
        SetupRequest.Approval(connectionId: connectionId, grant: grant, atMs: nowMs)
    }

    static func buildConnection(
        id: String = "c1", grant: String = "g1", signedInAt: Int64?, lastUsedAt: Int64 = nowMs, path: SignInPath = .unknown
    ) -> Connection {
        Connection(
            id: id, clientId: "client", clientName: "Claude", redirectUri: "https://claude.ai/callback",
            grant: grant, createdAt: nowMs, lastUsedAt: lastUsedAt, signedInAt: signedInAt, path: path
        )
    }
}

extension SetupFacts {
    func goingBack() -> SetupAttempt? {
        goingBack(to: shownChoices.count - 1)
    }

    func with(_ attempt: SetupAttempt) -> SetupFacts {
        SetupFixture.build(
            attempt, progress, isPaused: isPaused, isSharingAllowed: isSharingAllowed, areNoticesUndecided: areNoticesUndecided
        )
    }
}
