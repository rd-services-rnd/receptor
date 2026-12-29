import ReceptorCore
import SwiftUI

struct WelcomeFlow: View {
    @Environment(OwnerModel.self) private var model
    let onFinishLater: () -> Void
    @State private var path: [WelcomeStep] = []
    @State private var choices = WelcomeChoices()
    @State private var picked: PickedItem?

    var body: some View {
        NavigationStack(path: $path) {
            WelcomeIntroView(onStart: { path.append(.abilities) }, onFinishLater: onFinishLater)
                .navigationDestination(for: WelcomeStep.self) { step in
                    switch step {
                    case .abilities:
                        WelcomeAbilitiesView(
                            choices: $choices,
                            onReview: { showStep(after: .abilities) },
                            onSkip: onFinishLater
                        )
                    case .folder:
                        ShareFolderView(
                            title: ShareFolderText.title,
                            line: ShareFolderText.agentsCanRead,
                            skipLabel: "Skip",
                            onPick: { next in
                                picked = next
                                showStep(after: .folder)
                                return nil
                            },
                            onSkip: {
                                picked = nil
                                showStep(after: .folder)
                            }
                        )
                    case .health:
                        WelcomeHealthView(
                            onAgree: {
                                choices.agreeToHealth(atMs: model.clock.nowMs())
                                showStep(after: .health)
                            },
                            onDecline: {
                                choices.abilities.remove(.health)
                                showStep(after: .health)
                            }
                        )
                    case .review:
                        WelcomeReviewView(choices: $choices, picked: $picked)
                    }
                }
        }
        .tint(ReceptorPalette.text)
    }

    private func showStep(after step: WelcomeStep) {
        guard let next = choices.findNextStep(after: step) else {
            path = [.abilities]
            return
        }
        path.append(next)
    }
}
