import ReceptorCore
import SwiftUI

struct RequestChange: View {
    let change: ChangePreview

    var body: some View {
        VStack(alignment: .leading, spacing: Dimens.itemGap) {
            if let warning = change.warning {
                Label(warning, systemImage: "exclamationmark.triangle")
                    .font(ReceptorType.rowTitle)
                    .foregroundStyle(ReceptorPalette.ask)
                    .accessibilityIdentifier(ScreenIds.requestWarning)
                Divider()
            }
            ForEach(Array(change.rows.enumerated()), id: \.offset) { _, row in
                buildRow(row)
                    .accessibilityElement(children: .combine)
                Divider()
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier(ScreenIds.requestChange)
    }

    private func buildRow(_ row: ChangeRow) -> some View {
        VStack(alignment: .leading, spacing: Dimens.unit) {
            switch row {
            case .fact(let label, let value):
                buildLabel(label)
                buildValue(value)
            case .change(let label, let before, let after):
                buildLabel(label)
                buildSide("Now", value: before)
                buildSide("New", value: after)
            }
        }
    }

    private func buildSide(_ side: String, value: String) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(side)
                .font(ReceptorType.second)
                .foregroundStyle(ReceptorPalette.text2)
            buildValue(value)
        }
    }

    private func buildLabel(_ label: String) -> some View {
        Text(label)
            .font(ReceptorType.rowTitle)
            .foregroundStyle(ReceptorPalette.text)
    }

    private func buildValue(_ value: String) -> some View {
        Text(verbatim: value)
            .font(ReceptorType.body)
            .foregroundStyle(ReceptorPalette.text)
            .fixedSize(horizontal: false, vertical: true)
    }
}
