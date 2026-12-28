import ReceptorCore
import SwiftUI

struct AbilitiesView: View {
    @Environment(OwnerModel.self) private var model
    @Environment(OwnerProblems.self) private var problems
    @Binding var selection: IosAbility?

    var body: some View {
        List(selection: $selection) {
            Section {
                VStack(alignment: .leading, spacing: Dimens.unit) {
                    Text("On this \(DeviceWord.noun)")
                        .font(ReceptorType.screenTitle)
                        .foregroundStyle(ReceptorPalette.text)
                        .accessibilityAddTraits(.isHeader)
                    Text("Choose what agents can use.")
                        .font(ReceptorType.body)
                        .foregroundStyle(ReceptorPalette.text2)
                }
                .bareRow()
            }
            ForEach(AbilityGroup.allCases) { group in
                Section {
                    ForEach(group.abilities, id: \.self) { ability in
                        NavigationLink(value: ability) {
                            IconRow(symbolName: ability.symbolName, title: ability.label, detail: summary(ability))
                        }
                        .accessibilityIdentifier(ScreenIds.abilityRow(ability.key))
                        .selectableRowBackground(isSelected: ability == selection)
                    }
                } header: {
                    SectionTitle(title: group.title)
                }
            }
        }
        .receptorSelectableList(startsWith: .bareRow)
        .tabTitle(.abilities)
        .screenId(ScreenIds.abilities)
    }

    private func summary(_ ability: IosAbility) -> String {
        guard model.state.usableDeviceAbilities.contains(ability) else {
            return "Off"
        }
        guard !problems.facts.accessOff.contains(ability) else {
            return ProblemWords.accessOff
        }
        let names = model.agents.filter { $0.access.abilities.contains(ability) }.map(\.name)
        return names.isEmpty ? "On · Not shared with an agent" : NameList.build(names)
    }
}
