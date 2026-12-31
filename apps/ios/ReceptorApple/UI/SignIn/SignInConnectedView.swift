import ReceptorCore
import SwiftUI
import UIKit

struct SignInConnectedView: View {
    @Environment(OwnerModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @Environment(\.requestNotifier) private var notifier
    let result: SignInResult
    var onDone: (() -> Void)?
    @Environment(AddPhoneModel.self) private var addPhone
    @State private var photoAccess: IosAccess?
    @State private var place: QuestionPlace?

    var body: some View {
        List {
            Section {
                ConnectedNote(name: result.name)
            }
            Section {
                Text("“\(prompt)”")
                    .font(ReceptorType.body)
                    .foregroundStyle(ReceptorPalette.text)
            } footer: {
                VStack(alignment: .leading, spacing: Dimens.labelGap) {
                    if photoAccess == .limited {
                        Text("\(result.name) can see only the photos you selected.")
                    }
                    if result.abilities.isEmpty {
                        Text("Nothing is shared yet.")
                    }
                    if !SigningTeam.current.canReceivePush {
                        Text("Open Receptor to let agents in")
                    }
                }
                .font(ReceptorType.second)
                .foregroundStyle(ReceptorPalette.text2)
            }
            Section {
                VStack(alignment: .leading, spacing: Dimens.itemGap) {
                    NoticesHint()
                    actions
                }
                .bareRow(isAfterBareRow: true)
            }
        }
        .receptorList(startsWith: .card)
        .moreBelow()
        .onAppear { notifier?.removeNotices(threadId: ConnectedNotice.threadId) }
        .task {
            place = await addPhone.findPlace(in: result.app)
        }
        .task {
            if result.abilities.contains(.photos) {
                photoAccess = await model.accessAsker.findAccess(.photos)
            }
        }
        .screenId(ScreenIds.signInConnected)
    }

    private var prompt: String {
        result.buildPrompt(on: place)
    }

    @ViewBuilder
    private var actions: some View {
        if let link = result.app.buildAskLink(prompt: prompt) {
            AiAppLinkButton(link: link, identifier: ScreenIds.signInAsk, copying: prompt)
                .buttonStyle(CapsuleButtonStyle(kind: .ink))
            if let note = link.note {
                Text(note)
                    .font(ReceptorType.second)
                    .foregroundStyle(ReceptorPalette.text2)
            }
        } else {
            CopyButton(value: prompt, identifier: ScreenIds.signInAsk, title: "Copy question", capsule: .ink)
        }
        Button("Done") {
            model.finishQuestion(of: result.connectionId)
            onDone?() ?? dismiss()
        }
            .buttonStyle(CapsuleButtonStyle(kind: .outline))
            .accessibilityIdentifier(ScreenIds.signInDone)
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
