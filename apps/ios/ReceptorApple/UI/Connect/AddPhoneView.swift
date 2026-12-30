import ReceptorCore
import SwiftUI

struct AddPhoneView: View {
    @Environment(AddPhoneModel.self) private var addPhone
    @Environment(\.dynamicTypeSize) private var textSize
    let choice: AddPhoneChoice

    var body: some View {
        List {
            Section {
                VStack(alignment: .leading, spacing: Dimens.itemGap) {
                    ScreenHeading(title: text.buildHeading(choice))
                    if !textSize.isAccessibilitySize {
                        PhonesDrawing(count: drawnPhones)
                            .frame(maxWidth: .infinity)
                            .frame(height: Dimens.phonesPicture)
                            .clipShape(RoundedRectangle(cornerRadius: Dimens.groupRadius))
                    }
                    if choice.isReplaceFirst, let phone = choice.onlyOther {
                        TwoLineText(title: text.buildLinked(phone), detail: LastSeenText.build(phone))
                            .accessibilityElement(children: .combine)
                    }
                }
                .bareRow()
            }
            AddPhoneNotice(app: choice.app)
            Section {
                if choice.isReplaceFirst {
                    replaceRow
                    addRow
                } else {
                    addRow
                    replaceRow
                }
            }
            .disabled(addPhone.isAdding)
            AddPhoneProgress(app: choice.app)
        }
        .receptorList(startsWith: .bareRow)
        .screenId(ScreenIds.addPhone)
    }

    private var text: AddPhoneText {
        AddPhoneText(app: choice.app, model: DeviceWord.model)
    }

    private var drawnPhones: Int {
        choice.others.isEmpty || (choice.isReplaceFirst && choice.onlyOther != nil) ? 1 : 2
    }

    private var addRow: some View {
        AddPhoneRow(symbolName: "plus.circle", row: text.buildAdd(choice)) {
            Task { await addPhone.add() }
        }
        .accessibilityIdentifier(ScreenIds.addPhoneAdd)
    }

    @ViewBuilder
    private var replaceRow: some View {
        if let row = text.buildReplace(choice, lastSeen: choice.onlyOther.map(LastSeenText.build) ?? "") {
            AddPhoneRow(symbolName: "arrow.triangle.2.circlepath", row: row) { replace() }
                .accessibilityIdentifier(ScreenIds.addPhoneReplace)
        }
    }

    private func replace() {
        guard let phone = choice.onlyOther else {
            addPhone.isPicking = true
            return
        }
        Task { await addPhone.add(replacing: phone) }
    }
}

struct ReplacePhoneView: View {
    @Environment(AddPhoneModel.self) private var addPhone
    let choice: AddPhoneChoice

    var body: some View {
        List {
            Section {
                ScreenHeading(title: "Which phone are you replacing?")
                    .bareRow()
            }
            Section {
                ForEach(choice.others) { phone in
                    AddPhoneRow(symbolName: "iphone", row: buildRow(phone)) {
                        Task { await addPhone.add(replacing: phone) }
                    }
                    .accessibilityIdentifier(ScreenIds.replacePhoneRow(phone.device))
                }
            }
            .disabled(addPhone.isAdding)
            AddPhoneProgress(app: choice.app)
            ListActionsAtLargeText { cancel }
        }
        .receptorList(startsWith: .bareRow)
        .listActionsAtStandardText { cancel }
        .screenId(ScreenIds.replacePhone)
    }

    private var cancel: some View {
        Button("Cancel") { addPhone.isPicking = false }
            .buttonStyle(CapsuleButtonStyle(kind: .outline))
            .disabled(addPhone.isAdding)
            .accessibilityIdentifier(ScreenIds.replacePhoneCancel)
    }

    private func buildRow(_ phone: AgentPhone) -> AddPhoneText.Row {
        AddPhoneText(app: choice.app, model: DeviceWord.model)
            .buildPick(phone, among: choice.others, lastSeen: LastSeenText.build(phone))
    }
}
