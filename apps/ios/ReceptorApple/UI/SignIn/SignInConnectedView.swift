import ReceptorCore
import SwiftUI
import UIKit

struct SignInConnectedView: View {
    @Environment(OwnerModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    let result: SignInResult
    var onDone: (() -> Void)?
    @Environment(AddPhoneModel.self) private var addPhone
    @State private var photoAccess: IosAccess?
    @State private var place: QuestionPlace?

    var body: some View {
        List {
            Section {
                ConnectedNote(name: result.name, access: result.accessLine)
            }
            Section {
                Text("“\(prompt)”")
                    .font(ReceptorType.body)
                    .foregroundStyle(ReceptorPalette.text)
            } header: {
                if let place {
                    SectionTitle(title: place.label)
                }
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
            Section {
                VStack(alignment: .leading, spacing: Dimens.itemGap) {
                    NoticesHint(moment: .asking(result.name), isOwnSection: false)
                    actions
                }
                .bareRow(isAfterBareRow: true)
            }
        }
        .receptorList(startsWith: .card)
        .moreBelow()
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
        Button("Done") { onDone?() ?? dismiss() }
            .buttonStyle(CapsuleButtonStyle(kind: .outline))
            .accessibilityIdentifier(ScreenIds.signInDone)
    }
}

private struct ConnectedNote: View {
    @Environment(\.dynamicTypeSize) private var textSize
    let name: String
    let access: String?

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
        VStack(alignment: .leading, spacing: Dimens.unit) {
            Text("\(name) is connected")
                .font(ReceptorType.bannerTitle)
            if let access {
                Text(access)
                    .font(ReceptorType.second)
            }
        }
        .foregroundStyle(ReceptorPalette.ok)
    }
}
