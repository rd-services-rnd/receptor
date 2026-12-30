import ReceptorCore
import SwiftUI
import UIKit

struct SignInConnectedView: View {
    @Environment(OwnerModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL
    let result: SignInResult
    var onDone: (() -> Void)?
    @State private var photoAccess: IosAccess?

    var body: some View {
        List {
            Section {
                ConnectedNote(name: result.name)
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
                    if result.abilities.isEmpty {
                        Text("Nothing is shared yet. \(result.name) can suggest things, and only you can turn them on.")
                    }
                    if !SigningTeam.current.canReceivePush {
                        Text("Open Receptor to let agents in")
                    }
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
        Button("Done") { onDone?() ?? dismiss() }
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
    let name: String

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
                    title
                }
            }
        }
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(.isHeader)
        .listRowBackground(ReceptorPalette.okBg)
    }

    private var title: some View {
        Text("\(name) is connected")
            .font(ReceptorType.bannerTitle)
            .foregroundStyle(ReceptorPalette.ok)
    }
}
