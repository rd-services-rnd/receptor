import ReceptorCore
import SwiftUI
import UIKit

struct SignInConnectedView: View {
    @Environment(OwnerModel.self) private var model
    @Environment(\.openURL) private var openURL
    let result: SignInResult
    let onDone: () -> Void
    @State private var photoAccess: IosAccess?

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
                }
                .bareRow()
            }
            Section {
                Text("“\(result.prompt)”")
                    .font(ReceptorType.body)
                    .foregroundStyle(ReceptorPalette.text)
            } footer: {
                VStack(alignment: .leading, spacing: Dimens.labelGap) {
                    if photoAccess == .limited {
                        Text("\(result.name) can see only the photos you selected.")
                    }
                    Text(footer)
                }
                .font(ReceptorType.second)
                .foregroundStyle(ReceptorPalette.text2)
            }
            ListActionsAtLargeText { actions }
        }
        .receptorList(startsWith: .card)
        .listActionsAtStandardText { actions }
        .task {
            if result.abilities.contains(.photos) {
                photoAccess = await model.accessAsker.findAccess(.photos)
            }
        }
        .screenId(ScreenIds.signInConnected)
    }

    private var heading: String {
        result.abilities.isEmpty ? "Let \(result.name) help you choose" : "Your first question"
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
        Button("Done", action: onDone)
            .buttonStyle(CapsuleButtonStyle(kind: .outline))
            .accessibilityIdentifier(ScreenIds.signInDone)
    }

    private func ask(_ link: ConnectLink) {
        UIPasteboard.general.string = result.prompt
        openURL(link.url)
    }
}

private struct ConnectedNote: View {
    @Environment(\.dynamicTypeSize) private var textSize
    let result: SignInResult

    var body: some View {
        Group {
            if textSize.isAccessibilitySize {
                title
            } else {
                MarkBeside(alignment: .firstTextBaseline) {
                    Image(systemName: "checkmark")
                        .font(ReceptorType.bannerTitle)
                        .foregroundStyle(ReceptorPalette.ok)
                } content: {
                    VStack(alignment: .leading, spacing: Dimens.unit) {
                        title
                        Text(result.summary)
                            .font(ReceptorType.body)
                            .foregroundStyle(ReceptorPalette.text)
                    }
                }
            }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("\(titleText). \(result.summary)")
        .listRowBackground(ReceptorPalette.okBg)
    }

    private var titleText: String {
        "\(result.name) is connected"
    }

    private var title: some View {
        Text(titleText)
            .font(ReceptorType.bannerTitle)
            .foregroundStyle(ReceptorPalette.ok)
    }
}
