import ReceptorCore
import SwiftUI

struct WelcomeFlow: View {
    let onFinishLater: () -> Void
    @State private var path: [WelcomeStep] = []
    @State private var chosen: Set<IosAbility> = []
    @State private var picked: PickedItem?

    var body: some View {
        NavigationStack(path: $path) {
            WelcomeIntroView(onStart: { path.append(.abilities) }, onFinishLater: onFinishLater)
                .navigationDestination(for: WelcomeStep.self) { step in
                    switch step {
                    case .abilities:
                        WelcomeAbilitiesView(
                            chosen: $chosen,
                            onReview: { path.append(chosen.contains(.files) ? .folder : .review) },
                            onSkip: onFinishLater
                        )
                    case .folder:
                        ShareFolderView(
                            title: ShareFolderText.title,
                            line: ShareFolderText.agentsCanRead,
                            skipLabel: "Skip",
                            onPick: { next in
                                picked = next
                                path.append(.review)
                                return nil
                            },
                            onSkip: {
                                picked = nil
                                path.append(.review)
                            }
                        )
                    case .review:
                        WelcomeReviewView(chosen: $chosen, picked: $picked)
                    }
                }
        }
        .tint(ReceptorPalette.text)
    }
}
