import ReceptorCore
import SwiftUI

struct AskedAbilitySections: View {
    let question: SetupQuestion
    let agentName: String
    let isRefused: Bool
    @Binding var abilities: Set<IosAbility>
    @Binding var mode: ModeOption

    var body: some View {
        Section {
            if isRefused {
                AccessOffCard(words: .buildRefused(question.ability)).bareRow()
            } else {
                ToggleRow(isOn: .member(question.ability, of: $abilities)) {
                    IconRow(
                        symbolName: question.ability.symbolName,
                        title: question.ability.label,
                        detail: abilities.contains(question.ability)
                            ? question.buildSharing(agentName: agentName)
                            : "Off for \(agentName)"
                    )
                }
                .accessibilityIdentifier(ScreenIds.abilityToggle(question.ability.key))
            }
        } footer: {
            if !isRefused {
                FullAccessNote(abilities: abilities, agentName: agentName, isReadOnly: mode == .readOnly)
            }
        }
        ChangeAccessSection(line: "Everything else stays off. You can turn this off at any time.", mode: $mode)
    }
}

struct ChangeAccessSection: View {
    let line: String
    @Binding var mode: ModeOption
    @State private var isChoosingMode = false

    var body: some View {
        Section {
            if isChoosingMode {
                ModeChoiceRows(selected: mode) { mode = $0 }
            } else {
                IconRow(symbolName: mode.symbolName, title: mode.summary)
                ChevronButton(action: { withAnimation { isChoosingMode = true } }) {
                    Text("Change access")
                        .font(ReceptorType.body)
                        .foregroundStyle(ReceptorPalette.text)
                }
                .accessibilityIdentifier(ScreenIds.signInChangeAccess)
            }
        } footer: {
            Text(line)
                .font(ReceptorType.second)
                .foregroundStyle(ReceptorPalette.text2)
        }
    }
}
