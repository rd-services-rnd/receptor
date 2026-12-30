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
        ChangeAccessSection(line: "Nothing else is shared. You can turn this off in Receptor at any time.", mode: $mode)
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
                ChevronButton(action: { withAnimation { isChoosingMode = true } }) {
                    IconRow(symbolName: mode.symbolName, title: mode.label)
                }
                .accessibilityHint("Changes what it can do")
                .accessibilityIdentifier(ScreenIds.signInChangeAccess)
            }
        } footer: {
            Text(line)
                .font(ReceptorType.second)
                .foregroundStyle(ReceptorPalette.text2)
        }
    }
}
