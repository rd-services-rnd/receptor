import ReceptorCore
import SwiftUI

struct RequestStep: View {
    let heading: String?
    let step: AskedAct

    var body: some View {
        let rows = RequestRow.list(step)
        VStack(alignment: .leading, spacing: Dimens.itemGap) {
            if let heading {
                VStack(alignment: .leading, spacing: Dimens.labelGap) {
                    ForEach(RequestMarks.listTexts(step, deviceNoun: DeviceWord.noun), id: \.self) { RequestBand(text: $0) }
                    Text(verbatim: heading)
                        .font(ReceptorType.sectionTitle)
                        .foregroundStyle(ReceptorPalette.text)
                        .accessibilityAddTraits(.isHeader)
                }
            }
            if let change = step.change {
                RequestChange(change: change)
            }
            if !rows.isEmpty {
                RequestDetails(rows: rows)
                Divider()
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier(ScreenIds.requestStep(step.number))
    }
}
