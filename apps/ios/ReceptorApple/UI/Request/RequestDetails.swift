import SwiftUI

struct RequestDetails: View {
    let rows: [RequestRow]

    var body: some View {
        VStack(alignment: .leading, spacing: Dimens.itemGap) {
            ForEach(Array(rows.enumerated()), id: \.offset) { index, row in
                if index > 0 {
                    Divider()
                }
                buildRow(row)
            }
        }
        .font(ReceptorType.body)
        .foregroundStyle(ReceptorPalette.text)
    }

    @ViewBuilder
    private func buildRow(_ row: RequestRow) -> some View {
        switch row {
        case .fact(let label, let value):
            LabeledContent(label, value: value)
        case .note(let text):
            Text(text)
        case .keepOpen:
            Label("Keep Receptor open until it’s sent.", systemImage: "iphone")
        case .picture(let data):
            if let picture = UIImage(data: data) {
                Image(uiImage: picture)
                    .resizable()
                    .scaledToFit()
                    .frame(maxWidth: .infinity, maxHeight: Dimens.requestPicture)
                    .accessibilityLabel("Picture")
            }
        case .said(let text):
            Text(verbatim: text)
                .font(ReceptorType.second)
                .foregroundStyle(ReceptorPalette.text2)
                .accessibilityIdentifier(ScreenIds.requestReason)
        case .command(let line):
            Text("Command")
                .font(ReceptorType.second)
                .foregroundStyle(ReceptorPalette.text2)
            CodeText(value: line)
        }
    }
}
