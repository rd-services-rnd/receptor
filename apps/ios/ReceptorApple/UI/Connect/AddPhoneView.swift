import ReceptorCore
import SwiftUI

struct AddPhoneView: View {
    @Environment(AddPhoneModel.self) private var addPhone
    @Environment(SetupModel.self) private var setup
    let choice: AddPhoneChoice
    let attempt: SetupAttempt

    var body: some View {
        List {
            Section {
                VStack(alignment: .leading, spacing: Dimens.itemGap) {
                    AddPhoneHeading(title: text.buildHeading(choice), drawnPhones: drawnPhones)
                    if choice.isReplaceFirst, let phone = choice.onlyOther {
                        TwoLineText(title: text.buildLinked(phone), detail: LastSeenText.build(phone))
                            .accessibilityElement(children: .combine)
                    }
                    if let line = text.buildLine(choice) {
                        Text(line)
                            .font(ReceptorType.body)
                            .foregroundStyle(ReceptorPalette.text)
                    }
                }
                .bareRow()
            }
            ending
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

    @ViewBuilder
    private var ending: some View {
        if !addPhone.isAdding {
            SetupRequestSection(attempt: attempt, startsHere: true)
        }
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
        if choice.onlyOther == nil {
            ForEach(choice.possiblyThisPhone) { ReplacePhoneRow(phone: $0, choice: choice) }
        }
        if let row = text.buildReplace(choice, lastSeen: choice.onlyOther.map(LastSeenText.build) ?? "") {
            AddPhoneRow(symbolName: "arrow.triangle.2.circlepath", row: row) { replace() }
                .accessibilityIdentifier(ScreenIds.addPhoneReplace)
        }
    }

    private func replace() {
        guard let phone = choice.onlyOther else {
            setup.change { $0.choosing(.replacePhone) }
            return
        }
        Task { await addPhone.add(replacing: phone) }
    }
}

struct ReplacePhoneView: View {
    @Environment(AddPhoneModel.self) private var addPhone
    @Environment(SetupModel.self) private var setup
    let choice: AddPhoneChoice
    let attempt: SetupAttempt

    var body: some View {
        List {
            Section {
                VStack(alignment: .leading, spacing: Dimens.itemGap) {
                    AddPhoneHeading(title: "Which phone are you replacing?", drawnPhones: 2)
                }
                .bareRow()
            }
            if !addPhone.isAdding {
                SetupRequestSection(attempt: attempt, startsHere: true)
            }
            Section {
                ForEach(choice.others) { phone in
                    ReplacePhoneRow(phone: phone, choice: choice, onAnswer: stopPicking)
                }
            }
            .disabled(addPhone.isAdding)
            AddPhoneProgress(app: choice.app)
            Section { cancel.bareRow() }
        }
        .receptorList(startsWith: .bareRow)
        .moreBelow()
        .screenId(ScreenIds.replacePhone)
    }

    private var cancel: some View {
        Button("Cancel", action: stopPicking)
            .buttonStyle(CapsuleButtonStyle(kind: .outline))
            .disabled(addPhone.isAdding)
            .accessibilityIdentifier(ScreenIds.replacePhoneCancel)
    }

    private func stopPicking() {
        setup.change { $0.undoing(.replacePhone) }
    }
}

private struct ReplacePhoneRow: View {
    @Environment(AddPhoneModel.self) private var addPhone
    let phone: AgentPhone
    let choice: AddPhoneChoice
    var onAnswer: () -> Void = {}

    var body: some View {
        let row = AddPhoneText(app: choice.app, model: DeviceWord.model)
            .buildPick(phone, among: choice.others, lastSeen: LastSeenText.build(phone))
        AddPhoneRow(symbolName: "iphone", row: row) {
            Task {
                await addPhone.add(replacing: phone)
                onAnswer()
            }
        }
        .accessibilityIdentifier(ScreenIds.replacePhoneRow(phone.device))
    }
}
