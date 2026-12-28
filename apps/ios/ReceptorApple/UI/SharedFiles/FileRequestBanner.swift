import ReceptorCore
import SwiftUI

struct FileRequestBanner: View {
    let agentName: String
    let words: RequestWords
    let onReview: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: Dimens.labelGap) {
            Label("\(agentName) asks for a folder or file", systemImage: "questionmark.folder")
                .font(ReceptorType.bannerTitle)
                .foregroundStyle(ReceptorPalette.ask)
            Text(verbatim: words.quoted)
                .font(ReceptorType.body)
                .foregroundStyle(ReceptorPalette.text)
            Button("Review", action: onReview)
                .buttonStyle(CapsuleButtonStyle(kind: .ink, isFullWidth: false))
                .accessibilityIdentifier(ScreenIds.fileRequestReview)
        }
        .padding(Dimens.inset)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: Dimens.groupRadius).fill(ReceptorPalette.askBg))
        .overlay(RoundedRectangle(cornerRadius: Dimens.groupRadius).strokeBorder(ReceptorPalette.ask, lineWidth: Dimens.hairline))
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier(ScreenIds.fileRequestBanner)
    }
}
