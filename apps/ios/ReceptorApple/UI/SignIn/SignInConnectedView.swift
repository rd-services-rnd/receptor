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
                VStack(alignment: .leading, spacing: Dimens.itemGap) {
                    ReceptorMark()
                    if !SigningTeam.current.canReceivePush {
                        Text("Open Receptor to let agents in")
                            .font(ReceptorType.body)
                    }
                    Text("\(result.name) is connected")
                        .font(ReceptorType.screenTitle)
                        .foregroundStyle(ReceptorPalette.text)
                        .accessibilityAddTraits(.isHeader)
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
            } header: {
                SectionTitle(title: "Try asking \(result.name)")
            } footer: {
                Text("Your \(DeviceWord.noun) may take a few seconds to answer the first time.")
                    .font(ReceptorType.second)
                    .foregroundStyle(ReceptorPalette.text2)
            }
            Section {
                IconRow(symbolName: result.mode.symbolName, title: result.mode.label, detail: result.mode.buildOffer(canAskToChange: false))
            } header: {
                SectionTitle(title: "Mode")
            }
            Section {
                if result.abilities.isEmpty {
                    Text("Nothing shared yet.")
                        .font(ReceptorType.body)
                        .foregroundStyle(ReceptorPalette.text2)
                }
                ForEach(result.abilities, id: \.self) { ability in
                    IconRow(symbolName: ability.symbolName, title: ability.label)
                }
            } header: {
                SectionTitle(title: "Shared abilities")
            }
            ListActionsAtLargeText { actions }
        }
        .receptorList(startsWith: .bareRow)
        .listActionsAtStandardText { actions }
        .task { noticePermission = await notifier?.findPermission() }
        .screenId(ScreenIds.signInConnected)
    }

    @ViewBuilder
    private var actions: some View {
        if !textSize.isAccessibilitySize {
            noticesText
        }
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
