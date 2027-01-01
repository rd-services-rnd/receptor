import ReceptorCore
import SwiftUI

struct RequestSheet: View {
    @Environment(OwnerModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @Environment(\.dynamicTypeSize) private var textSize
    let request: CommandAsk
    @State private var isArmed = false
    @State private var isAsking = false
    @State private var message: String?

    var body: some View {
        Group {
            if model.pendingAsk?.id == request.id {
                content
            } else {
                ended
            }
        }
        .background(ReceptorPalette.surface)
        .presentationDetents([.large])
        .sheetFitsContent()
        .presentationBackground(ReceptorPalette.surface)
        .screenId(ScreenIds.request)
    }

    private var content: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Dimens.section) {
                RequestHeader(request: request)
                VStack(alignment: .leading, spacing: Dimens.labelGap) {
                    ForEach(RequestMarks.listTexts(request, deviceNoun: DeviceWord.noun), id: \.self) { RequestBand(text: $0) }
                    Text(verbatim: request.title)
                        .font(ReceptorType.title)
                        .foregroundStyle(ReceptorPalette.text)
                        .accessibilityAddTraits(.isHeader)
                }
                if request.command == .camPhoto {
                    Text(verbatim: CameraText.request)
                        .font(ReceptorType.body)
                        .foregroundStyle(ReceptorPalette.text)
                }
                if let change = request.change {
                    RequestChange(change: change)
                }
                ForEach(request.steps, id: \.number) { step in
                    RequestStep(heading: request.findHeading(step), step: step)
                }
                RequestDetails(rows: RequestRow.list(request, modeLabel: model.findAgent(request.agentId)?.modeLabel))
                if let message {
                    ProofErrorRow(message: message)
                }
                PageActionsAtLargeText { answers }
            }
            .padding(Dimens.inset)
            .frame(maxWidth: Dimens.readableWidth)
            .frame(maxWidth: .infinity)
        }
        .moreBelow(background: ReceptorPalette.surface)
        .actionsAtStandardText(background: ReceptorPalette.surface) { answers }
        .onAppear { model.shownAskId = request.id }
        .onDisappear {
            if model.shownAskId == request.id {
                model.shownAskId = nil
            }
        }
        .task(id: request.id) {
            isArmed = false
            isArmed = await AnswerGuard.waitForArming()
        }
    }

    @ViewBuilder
    private var answers: some View {
        if textSize.isAccessibilitySize, let item = request.onlyItem {
            RequestItemLine(item: item)
        }
        Button(action: approve) {
            ProofLabel(verb: request.approveVerb, biometry: model.biometry)
        }
        .buttonStyle(CapsuleButtonStyle(kind: .ink))
        .overlay { ArmingFill(isArmed: isArmed).id(request.id) }
        .disabled(!isArmed || isAsking)
        .accessibilityIdentifier(ScreenIds.requestApprove)
        Button("Don’t allow", action: decline)
            .buttonStyle(CapsuleButtonStyle(kind: .outline))
            .disabled(!isArmed || isAsking)
            .accessibilityIdentifier(ScreenIds.requestDecline)
        Button("Something wrong? Pause", action: pause)
            .buttonStyle(QuietButtonStyle())
            .accessibilityIdentifier(ScreenIds.requestPause)
    }

    private var ended: some View {
        EndedPage(
            symbolName: "clock",
            title: "This request has ended",
            line: "You answered it, or time ran out.",
            background: ReceptorPalette.surface,
            closeId: ScreenIds.requestEnded
        ) { dismiss() }
    }

    private func approve() {
        guard isArmed else {
            return
        }
        message = nil
        isAsking = true
        Task {
            let proof = await model.approvePendingAsk(id: request.id)
            isAsking = false
            guard proof == .proven else {
                message = ProofMessage.find(proof, biometry: model.biometry)
                return
            }
            dismiss()
        }
    }

    private func decline() {
        guard isArmed else {
            return
        }
        model.declinePendingAsk(id: request.id)
        dismiss()
    }

    private func pause() {
        message = nil
        Task {
            let proof = await model.pauseEverything()
            guard proof == .proven else {
                message = ProofMessage.find(proof, biometry: model.biometry)
                return
            }
            dismiss()
        }
    }
}
