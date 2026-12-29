import ReceptorCore
import SwiftUI
import UIKit

struct SignInConnectedView: View {
    static let noticesLine = "Next, iOS asks about notifications. They tell you when an agent needs an answer."

    @Environment(\.requestNotifier) private var notifier
    @Environment(\.openURL) private var openURL
    @Environment(\.dynamicTypeSize) private var textSize
    let result: SignInResult
    let onDone: () -> Void
    @State private var noticePermission: NoticePermission?

    var body: some View {
        List {
            Section {
                ConnectedNote(result: result)
            }
            Section {
                VStack(alignment: .leading, spacing: Dimens.itemGap) {
                    if !SigningTeam.current.canReceivePush {
                        Text("Open Receptor to let agents in")
                            .font(ReceptorType.body)
                    }
                    ScreenHeading(title: heading)
                    if textSize.isAccessibilitySize {
                        noticesText
                    }
                }
                .bareRow()
            }
            Section {
                Text("“\(result.prompt)”")
                    .font(ReceptorType.body)
                    .foregroundStyle(ReceptorPalette.text)
            } footer: {
                Text(footer)
                    .font(ReceptorType.second)
                    .foregroundStyle(ReceptorPalette.text2)
            }
            ListActionsAtLargeText { actions }
        }
        .receptorList(startsWith: .card)
        .listActionsAtStandardText { actions }
        .task { noticePermission = await notifier?.findPermission() }
        .screenId(ScreenIds.signInConnected)
    }

    private var heading: String {
        result.abilities.isEmpty ? "Let \(result.name) help you choose" : "Ask your first question"
    }

    private var footer: String {
        result.abilities.isEmpty
            ? "\(result.name) can suggest things. Only you can turn them on."
            : "Your \(DeviceWord.noun) may take a few seconds to answer the first time."
    }

    @ViewBuilder
    private var actions: some View {
        if let link = result.app.buildAskLink(prompt: result.prompt) {
            Button(link.title) { ask(link) }
                .buttonStyle(CapsuleButtonStyle(kind: .ink))
                .accessibilityIdentifier(ScreenIds.signInAsk)
            if let note = link.note {
                Text(note)
                    .font(ReceptorType.second)
                    .foregroundStyle(ReceptorPalette.text2)
            }
        } else {
            CopyButton(value: result.prompt, identifier: ScreenIds.signInAsk, title: "Copy question", capsule: .ink)
        }
        if !textSize.isAccessibilitySize {
            noticesText
        }
        Button("Done", action: finish)
            .buttonStyle(CapsuleButtonStyle(kind: .outline))
            .accessibilityIdentifier(ScreenIds.signInDone)
    }

    @ViewBuilder
    private var noticesText: some View {
        if let line = Self.findNoticesLine(noticePermission) {
            Text(line)
                .font(ReceptorType.second)
                .foregroundStyle(ReceptorPalette.text2)
                .frame(maxWidth: .infinity, alignment: .leading)
        }
    }

    static func findNoticesLine(_ permission: NoticePermission?) -> String? {
        permission == .notAsked ? noticesLine : nil
    }

    private func ask(_ link: ConnectLink) {
        UIPasteboard.general.string = result.prompt
        openURL(link.url)
    }

    private func finish() {
        onDone()
        Task { await notifier?.askPermissionIfUndecided() }
    }
}

private struct ConnectedNote: View {
    let result: SignInResult

    var body: some View {
        MarkBeside(alignment: .firstTextBaseline) {
            Image(systemName: "checkmark")
                .font(ReceptorType.bannerTitle)
                .foregroundStyle(ReceptorPalette.ok)
                .accessibilityHidden(true)
        } content: {
            VStack(alignment: .leading, spacing: Dimens.unit) {
                Text("\(result.name) is connected")
                    .font(ReceptorType.bannerTitle)
                    .foregroundStyle(ReceptorPalette.ok)
                Text(result.summary)
                    .font(ReceptorType.body)
                    .foregroundStyle(ReceptorPalette.text)
            }
        }
        .accessibilityElement(children: .combine)
        .listRowBackground(ReceptorPalette.okBg)
    }
}
