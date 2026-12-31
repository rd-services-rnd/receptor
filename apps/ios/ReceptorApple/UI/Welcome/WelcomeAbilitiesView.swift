import ReceptorCore
import SwiftUI

struct WelcomeAbilitiesView: View {
    private let title = "What your AI app can do"
    @Environment(OwnerModel.self) private var model

    var body: some View {
        List {
            Section {
                VStack(alignment: .leading, spacing: Dimens.itemGap) {
                    ScreenHeading(title: title)
                    Text("You choose what to turn on.")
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
        }
        .receptorList(startsWith: .bareRow)
        .titledByHeading(title)
        .screenId(ScreenIds.welcomeAbilities)
    }
}
