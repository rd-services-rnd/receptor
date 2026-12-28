import ReceptorCore
import SwiftUI

struct WelcomeAbilitiesView: View {
    private let title = "Choose what to share"
    @Environment(OwnerModel.self) private var model
    @Binding var choices: WelcomeChoices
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
                    SectionLinkButton(link: .selectAll(AbilityGroup.ordered.filter(model.isOnDevice), in: $choices.abilities))
                        .frame(maxWidth: .infinity, alignment: .trailing)
                }
                .bareRow()
            }
            ForEach(AbilityGroup.listOffered(isOnDevice: model.isOnDevice)) { group in
                Section {
                    ForEach(group.abilities.filter(model.isOnDevice), id: \.self) { ability in
                        ToggleRow(isOn: .member(ability, of: $choices.abilities)) {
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
            .disabled(choices.abilities.isEmpty)
            .accessibilityIdentifier(ScreenIds.welcomeReview)
        Button("Skip for now", action: onSkip)
            .buttonStyle(QuietButtonStyle())
            .accessibilityIdentifier(ScreenIds.welcomeSkip)
    }
}
