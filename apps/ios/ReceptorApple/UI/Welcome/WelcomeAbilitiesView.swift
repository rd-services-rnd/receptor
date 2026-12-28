import ReceptorCore
import SwiftUI

struct WelcomeAbilitiesView: View {
    private let title = "Choose what to share"
    @Binding var chosen: Set<IosAbility>
    let onReview: () -> Void
    let onSkip: () -> Void

    var body: some View {
        List {
            Section {
                VStack(alignment: .leading, spacing: Dimens.itemGap) {
                    ScreenHeading(title: title)
                    Text("Nothing is shared until you choose.")
                        .font(ReceptorType.body)
                        .foregroundStyle(ReceptorPalette.text)
                }
                .bareRow()
            }
            ForEach(AbilityGroup.atWelcome) { group in
                Section {
                    ForEach(group.abilities, id: \.self) { ability in
                        ToggleRow(isOn: .member(ability, of: $chosen)) {
                            IconRow(symbolName: ability.symbolName, title: ability.label)
                        }
                        .accessibilityIdentifier(ScreenIds.abilityToggle(ability.key))
                    }
                } header: {
                    SectionTitle(title: group.title)
                }
            }
            ListActionsAtLargeText { actions }
        }
        .receptorList(startsWith: .bareRow)
        .titledByHeading(title)
        .toolbarBackground(ReceptorPalette.bg, for: .navigationBar)
        .toolbarBackgroundVisibility(.visible, for: .navigationBar)
        .moreBelow()
        .actionsAtStandardText { actions }
        .screenId(ScreenIds.welcomeAbilities)
    }

    @ViewBuilder
    private var actions: some View {
        Button("Review", action: onReview)
            .buttonStyle(CapsuleButtonStyle(kind: .ink))
            .disabled(chosen.isEmpty)
            .accessibilityIdentifier(ScreenIds.welcomeReview)
        Button("Skip for now", action: onSkip)
            .buttonStyle(QuietButtonStyle())
            .accessibilityIdentifier(ScreenIds.welcomeSkip)
    }
}
