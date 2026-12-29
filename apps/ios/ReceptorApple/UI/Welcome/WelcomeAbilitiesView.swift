import ReceptorCore
import SwiftUI

struct WelcomeAbilitiesView: View {
    private let title = "What your AI app can do"
    @Environment(OwnerModel.self) private var model
    let onSetUp: () -> Void

    var body: some View {
        List {
            Section {
                VStack(alignment: .leading, spacing: Dimens.itemGap) {
                    ScreenHeading(title: title)
                    Text("You choose what to turn on, after you sign in.")
                        .font(ReceptorType.body)
                        .foregroundStyle(ReceptorPalette.text2)
                }
                .bareRow()
            }
            ForEach(AbilityGroup.listOffered(isOnDevice: model.isOnDevice)) { group in
                Section {
                    ForEach(group.abilities.filter(model.isOnDevice), id: \.self) { ability in
                        IconRow(symbolName: ability.symbolName, title: ability.label, detail: "“\(ability.examplePrompt)”")
                    }
                } header: {
                    SectionTitle(title: group.title)
                }
            }
            ListActionsAtLargeText { setUp }
        }
        .receptorList(startsWith: .bareRow)
        .titledByHeading(title)
        .listActionsAtStandardText { setUp }
        .screenId(ScreenIds.welcomeAbilities)
    }

    private var setUp: some View {
        Button("Set up Receptor", action: onSetUp)
            .buttonStyle(CapsuleButtonStyle(kind: .ink))
            .accessibilityIdentifier(ScreenIds.welcomeSetUp)
    }
}
