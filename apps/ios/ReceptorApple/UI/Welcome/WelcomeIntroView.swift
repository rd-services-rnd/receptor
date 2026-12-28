import SwiftUI

struct WelcomeIntroView: View {
    let onStart: () -> Void
    let onFinishLater: () -> Void

    var body: some View {
        List {
            Section {
                VStack(alignment: .leading, spacing: Dimens.itemGap) {
                    HStack(spacing: Dimens.labelGap) {
                        ReceptorMark()
                        Text("Receptor")
                            .font(ReceptorType.brand)
                    }
                    .accessibilityElement(children: .combine)
                    Text("Choose what your agents can do")
                        .font(ReceptorType.screenTitle)
                        .accessibilityAddTraits(.isHeader)
                }
                .foregroundStyle(ReceptorPalette.text)
                .bareRow()
            }
            Section {
                IconRow(symbolName: AppTab.abilities.symbolName, title: "Choose what to share")
                IconRow(symbolName: "checkmark.shield", title: "Set a mode for each agent")
            } header: {
                SectionTitle(title: "How it works")
            }
            Section {
                IconRow(symbolName: "clock", title: "Review Activity")
                IconRow(symbolName: "pause.circle", title: "Pause at any time")
            } header: {
                SectionTitle(title: "You stay in control")
            }
            ListActionsAtLargeText { actions }
        }
        .receptorList(startsWith: .bareRow)
        .toolbar(.hidden, for: .navigationBar)
        .listActionsAtStandardText { actions }
        .screenId(ScreenIds.welcome)
    }

    @ViewBuilder
    private var actions: some View {
        Button("Get started", action: onStart)
            .buttonStyle(CapsuleButtonStyle(kind: .ink))
            .accessibilityIdentifier(ScreenIds.welcomeGetStarted)
        Button("Finish later", action: onFinishLater)
            .buttonStyle(QuietButtonStyle())
            .accessibilityIdentifier(ScreenIds.welcomeFinishLater)
    }
}
