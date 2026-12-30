import ReceptorCore
import SwiftUI

struct StateHeader: View {
    @Environment(OwnerModel.self) private var model
    let nowMs: Int64
    let access: PhoneAccess
    let onPause: () -> Void
    @State private var message: String?

    var body: some View {
        VStack(alignment: .leading, spacing: Dimens.labelGap) {
            ViewThatFits(in: .horizontal) {
                HStack(spacing: Dimens.itemGap) {
                    stateWord
                    Spacer(minLength: Dimens.labelGap)
                    pauseButton
                    toggle
                }
                VStack(alignment: .leading, spacing: Dimens.itemGap) {
                    HStack {
                        stateWord
                        Spacer(minLength: Dimens.labelGap)
                        toggle
                    }
                    pauseButton
                }
                VStack(alignment: .leading, spacing: Dimens.itemGap) {
                    stateWord
                    HStack {
                        pauseButton
                        Spacer(minLength: Dimens.labelGap)
                        toggle
                    }
                }
            }
            .fixedSize(horizontal: false, vertical: true)
            Text(line)
                .font(ReceptorType.second)
                .foregroundStyle(ReceptorPalette.text2)
            if let message {
                Text(message)
                    .font(ReceptorType.second)
                    .foregroundStyle(ReceptorPalette.danger)
            }
        }
    }

    private var isPaused: Bool {
        model.state.pause.isPaused
    }

    private var stateWord: some View {
        Text(accessWord)
            .font(ReceptorType.state)
            .foregroundStyle(accessColour)
            .accessibilityIdentifier(ScreenIds.homeState)
    }

    private var accessWord: String {
        switch access {
        case .on: "On"
        case .paused: "Paused"
        case .unreachable: "Unreachable"
        }
    }

    private var accessColour: Color {
        switch access {
        case .on: ReceptorPalette.ok
        case .paused: ReceptorPalette.text2
        case .unreachable: ReceptorPalette.danger
        }
    }

    @ViewBuilder
    private var pauseButton: some View {
        if !isPaused {
            Button(action: onPause) {
                Label("Pause", systemImage: "pause")
            }
            .labelStyle(PillLabelStyle())
            .buttonStyle(PillButtonStyle())
            .accessibilityIdentifier(ScreenIds.homePause)
        }
    }

    private var toggle: some View {
        Toggle("Receptor", isOn: Binding(get: { !isPaused }, set: { change(isOn: $0) }))
            .labelsHidden()
            .tint(ReceptorPalette.ok)
            .accessibilityIdentifier(ScreenIds.homeToggle)
    }

    private var line: String {
        if case .paused(let atMs) = model.state.pause {
            return Self.buildPausedLine(atMs: atMs, nowMs: nowMs)
        }
        if case .unreachable(.failing(let message)) = access {
            return message
        }
        let counts = AgentSignIn.counts(model.agents.map(\.signIn))
        if counts.signedOut > 0 && counts.paused > 0 {
            return "\(counts.active) active · \(counts.paused) paused · \(counts.signedOut) signed out"
        }
        if counts.signedOut > 0 {
            return "\(counts.active) active · \(counts.signedOut) signed out"
        }
        if counts.paused > 0 {
            return "\(counts.active) active · \(counts.paused) paused"
        }
        guard let latest = model.agents.max(by: { $0.latestAtMs < $1.latestAtMs }) else {
            return EmptyText.noAgents
        }
        let count = Plural.build(model.agents.count, "agent", "agents")
        return "\(count) · \(latest.buildLatest(usedWord: "Last used", nowMs: nowMs))"
    }

    static func buildPausedLine(atMs: Int64, nowMs: Int64) -> String {
        let isToday = PastDay.find(TimeText.toDate(atMs), now: TimeText.toDate(nowMs)) == .today
        let moment = PastDay.buildClockWithDay(atMs, nowMs: nowMs)
        return isToday ? "You paused access at \(moment)." : "You paused access \(moment)."
    }

    private func change(isOn: Bool) {
        message = nil
        Task {
            guard isOn else {
                let proof = await model.pauseEverything()
                message = ProofMessage.find(proof, biometry: model.biometry)
                return
            }
            let proof = await model.resumeEverything()
            message = ProofMessage.find(proof, biometry: model.biometry)
        }
    }
}
