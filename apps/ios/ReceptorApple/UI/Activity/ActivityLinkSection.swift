import ReceptorCore
import SwiftUI

struct ActivityLinkSection: View {
    @Environment(ActivityItemsModel.self) private var items
    @Environment(\.scenePhase) private var phase
    let link: ActivityLink
    let isSharedVersionGone: Bool
    let nowMs: Int64
    @State private var shownUrl: String?
    @State private var message: String?
    @State private var isAsking = false

    var body: some View {
        let state = items.findState(link, nowMs: nowMs)
        let text = items.buildText(link, state: state, nowMs: nowMs)
        Section {
            if let endNote = isBroken(state) ? ActivityItemText.linkBroken : text.endNote {
                Text(endNote)
                    .foregroundStyle(ReceptorPalette.text2)
            }
            if isBroken(state) {
                endButton
            } else {
                ForEach(text.rows, id: \.label) { row in
                    LabeledContent(row.label, value: row.value)
                }
                if state == .working {
                    actions
                }
            }
            if let message {
                ProofErrorRow(message: message)
            }
        } header: {
            SectionTitle(title: "Link")
        }
    }

    @ViewBuilder
    private var actions: some View {
        if let shownUrl {
            VStack(alignment: .leading, spacing: Dimens.itemGap) {
                CodeText(value: shownUrl)
                    .accessibilityIdentifier(ScreenIds.activityLinkUrl)
                CopyButton(value: shownUrl, identifier: ScreenIds.activityLinkCopy, title: "Copy link")
            }
            .padding(.vertical, Dimens.labelGap)
            .alignmentGuide(.listRowSeparatorLeading) { $0[.leading] }
            .onChange(of: phase) {
                if Self.hidesLink(in: phase) {
                    self.shownUrl = nil
                }
            }
        } else if link.device == nil {
            Button("Show link", action: show)
                .foregroundStyle(ReceptorPalette.text)
                .disabled(isAsking)
                .accessibilityIdentifier(ScreenIds.activityLinkShow)
        }
        endButton
    }

    static func hidesLink(in phase: ScenePhase) -> Bool {
        phase != .active
    }

    private var endButton: some View {
        Button("End link", role: .destructive, action: end)
            .foregroundStyle(ReceptorPalette.danger)
            .accessibilityIdentifier(ScreenIds.activityLinkEnd)
    }

    private func isBroken(_ state: ActivityLinkState) -> Bool {
        state == .working && link.direction == .download && isSharedVersionGone
    }

    private func show() {
        message = nil
        isAsking = true
        Task {
            let shown = await items.show(link)
            isAsking = false
            switch shown {
            case .url(let url): shownUrl = url
            case .notProven(let proof): message = ProofMessage.find(proof, biometry: items.owner.biometry)
            case .offline: message = ActivityItemText.linkOffline
            case .ended: break
            }
        }
    }

    private func end() {
        shownUrl = nil
        message = items.end(link) ? nil : ActivityItemText.linkNotEnded
    }
}
