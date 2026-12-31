import Foundation
import ReceptorCore
import UIKit
@testable import Receptor

struct FakeAccessSource: IosAccessSource {
    let fake: FakeAccess
    var beforeAnswer: @Sendable () async -> Void = {}

    func findAccess() -> IosAccess {
        fake.find()
    }

    func askAccess() async -> IosAccess {
        let answer = fake.ask()
        await beforeAnswer()
        return answer
    }
}

@MainActor
final class AskOnSwitchFixture {
    nonisolated static let withPermission: [IosAbility] = [
        .contacts, .calendar, .reminders, .photos, .agentNotifications, .camera, .location, .motion,
    ]

    let temporary: TemporaryFolder
    let biometric: CountingBiometric
    let model: OwnerModel
    let fakes: [IosAbility: FakeAccess]
    private(set) var askedInOrder: [IosAbility] = []
    private(set) var answerCount = 0
    var isScreenBusy = false
    var beforeAccessAnswer: @MainActor () async -> Void = {}
    var whileInactive: () -> Void = {}

    init(
        _ access: IosAccess = .notAsked,
        afterAsk: IosAccess = .granted,
        exceptions: [IosAbility: FakeAccess] = [:],
        biometric answer: BiometricOutcome = .approved,
        activity: [UIApplication.State] = [.active]
    ) throws {
        temporary = try TemporaryFolder()
        biometric = CountingBiometric(answer: answer)
        let clock = FixedClock(nowValueMs: CapabilityFixture.nowMs)
        model = OwnerModel(
            ownerStore: FileOwnerStore(folder: temporary.folder),
            oauthStore: InMemoryOAuthStore(),
            audit: AuditLog(store: InMemoryAuditStore(), clock: clock),
            biometric: biometric,
            clock: clock,
            status: FileStatusPublisher(folder: temporary.folder)
        )
        fakes = Dictionary(uniqueKeysWithValues: IosAbility.allCases.map {
            ($0, exceptions[$0] ?? FakeAccess(access, afterAsk: afterAsk))
        })
        model.accessAsker = IosAccessAsker(
            sources: fakes.mapValues { fake in
                FakeAccessSource(fake: fake) { [weak self] in await self?.beforeAccessAnswer() }
            },
            activity: AppActivityFixture.build(activity) { [weak self] in self?.whileInactive() }
        )
        model.setupStore = buildSetupStore()
        model.accessAsker.onAnswer = { [weak self] in self?.noteAnswer() }
    }

    func save(_ state: OwnerState) {
        _ = model.ownerStore.save(state)
        model.refresh()
    }

    func connect(_ agents: [String: Set<IosAbility>], device: Set<IosAbility> = []) {
        model.authority = AuthServer(
            store: model.oauthStore,
            clock: model.clock,
            onPending: { _ in },
            ids: SystemIds.build(),
            recordInputFailure: { _ in },
            pairing: PairingWindow(clock: model.clock)
        )
        for id in agents.keys {
            model.oauthStore.saveConnection(OwnerFixture.buildConnection(id: id, name: id.capitalized))
        }
        save(OwnerState(
            hasFinishedWelcome: true,
            pause: .on,
            deviceAbilities: device,
            agents: agents.mapValues { AgentAccess(record: .build(.careful), abilities: $0, pause: .on) }
        ))
    }

    func startSetup(_ question: SetupQuestion?, app: ConnectApp? = nil) {
        let asked = SetupAttempt.firstLaunch.showing(question).choosing(question == nil ? .helpMeChoose : .pickedQuestion)
        model.changeSetup(app.map { asked.choosing(.app($0)) } ?? asked)
    }

    func buildSetupStore() -> VersionedFileStore<SetupPlace> {
        VersionedFileStore(folder: temporary.folder, name: .setupProgress, unreadableName: .setupProgressUnreadable)
    }

    func writeSetupFile(_ data: Data) throws {
        try data.write(to: temporary.folder.fileUrl(.setupProgress))
    }

    func buildRound() -> OpenAccessRound {
        OpenAccessRound(
            model: model,
            store: VersionedFileStore(folder: temporary.folder, name: .accessAsks, unreadableName: .accessAsksUnreadable),
            isScreenBusy: { [weak self] in self?.isScreenBusy == true }
        )
    }

    func countAsks(_ ability: IosAbility) -> Int {
        fakes[ability]?.askCount ?? 0
    }

    var totalAsks: Int {
        fakes.values.map(\.askCount).reduce(0, +)
    }

    private func noteAnswer() {
        answerCount += 1
        askedInOrder += AbilityGroup.ordered.filter { countAsks($0) > 0 && !askedInOrder.contains($0) }
    }
}
