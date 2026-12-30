import ReceptorCore
import SwiftUI

struct NotLinkedCard: View {
    let onLinkAgain: () -> Void

    var body: some View {
        ProblemCard(words: .buildNotLinked(deviceNoun: DeviceWord.noun), tone: .danger) {
            Button("Link again", action: onLinkAgain)
                .accessibilityIdentifier(ScreenIds.homeLinkAgain)
        }
    }
}

struct ProblemCards: View {
    @Environment(OwnerProblems.self) private var problems
    let showActivity: () -> Void

    var body: some View {
        if !problems.facts.accessOff.isEmpty {
            AccessOffCard(words: .buildAccessOff(problems.facts.accessOff))
        }
        if let alteration = problems.facts.alteration, !problems.isDismissed(alteration.problem) {
            ActivityChangedCard(problem: alteration.problem, showActivity: showActivity)
        }
        if let pause = problems.facts.usagePause, !problems.isDismissed(pause.problem) {
            UsageLimitCard(pause: pause)
        }
    }
}

struct ActivityChangedCard: View {
    let problem: OwnerProblem
    let showActivity: () -> Void

    var body: some View {
        ProblemCard(words: .activityChanged, tone: .danger) {
            Button("Open Activity", action: showActivity)
                .accessibilityIdentifier(ScreenIds.homeOpenActivity)
            DismissButton(problem: problem)
        }
    }
}

struct UsageLimitCard: View {
    let pause: UsagePause

    var body: some View {
        ProblemCard(words: .buildUsageLimit(pause), tone: .ask) {
            DismissButton(problem: pause.problem)
        }
    }
}

struct NoticesOffCard: View {
    @Environment(\.openURL) private var openURL

    var body: some View {
        ProblemCard(title: ProblemWords.noticesOff, tone: .calm) {
            Button("Open Settings") { SystemSettings.open(.notifications, with: openURL) }
                .accessibilityIdentifier(ScreenIds.homeFixNotices)
        }
    }
}

struct NoticesOfferCard: View {
    @Environment(OwnerProblems.self) private var problems
    @Environment(\.requestNotifier) private var notifier

    var body: some View {
        ProblemCard(words: .noticesOffer, tone: .calm) {
            Button("Turn on notifications", action: askIos)
                .accessibilityIdentifier(ScreenIds.homeOfferNotices)
        }
    }

    private func askIos() {
        Task {
            await notifier?.askPermissionIfUndecided()
            await problems.check()
        }
    }
}

struct RefreshOffCard: View {
    @Environment(\.openURL) private var openURL

    var body: some View {
        ProblemCard(words: .buildRefreshOff(deviceNoun: DeviceWord.noun), tone: .calm) {
            Button("Open Settings") { SystemSettings.open(.app, with: openURL) }
                .accessibilityIdentifier(ScreenIds.homeOpenRefreshSettings)
        }
    }
}

private struct DismissButton: View {
    @Environment(OwnerProblems.self) private var problems
    let problem: OwnerProblem

    var body: some View {
        Button("Dismiss") {
            Task { await problems.dismiss(problem) }
        }
        .accessibilityIdentifier(ScreenIds.homeDismiss(problem.concern.key))
    }
}
