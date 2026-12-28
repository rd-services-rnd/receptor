import SwiftUI
import UIKit

struct CopyButton: View {
    let value: String
    var identifier = ScreenIds.connectCopy
    var title = "Copy"
    var capsule: CapsuleKind?
    @State private var isCopied = false

    var body: some View {
        Group {
            if let capsule {
                button.buttonStyle(CapsuleButtonStyle(kind: capsule))
            } else {
                button.labelStyle(PillLabelStyle()).buttonStyle(PillButtonStyle())
            }
        }
        .accessibilityIdentifier(identifier)
        .onChange(of: value) { isCopied = false }
    }

    private var button: some View {
        Button {
            UIPasteboard.general.string = value
            isCopied = true
        } label: {
            Label(isCopied ? "Copied" : title, systemImage: isCopied ? "checkmark" : "doc.on.doc")
        }
    }
}

struct CodeText: View {
    private static let unhyphenated = Locale.Language(identifier: "zxx")
    let value: String

    var body: some View {
        Text(value)
            .font(ReceptorType.mono)
            .typesettingLanguage(Self.unhyphenated)
            .foregroundStyle(ReceptorPalette.text)
            .textSelection(.enabled)
            .padding(Dimens.itemGap)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(RoundedRectangle(cornerRadius: Dimens.codeRadius).fill(ReceptorPalette.bg))
    }
}
