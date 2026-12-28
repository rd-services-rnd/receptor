import ReceptorCore
import SwiftUI

struct ConnectReconnectSteps: View {
    let app: ConnectApp
    let url: String

    var body: some View {
        let reconnect = app.reconnectSteps
        NumberedSteps(lines: reconnect.steps, isNumbered: reconnect.steps.count > 1)
        if let note = reconnect.note {
            Text(note)
                .font(ReceptorType.second)
                .foregroundStyle(ReceptorPalette.text2)
        }
        DisclosureGroup("Need the address?") {
            ConnectValue(value: url, copyTitle: AddressText.copyAddress)
        }
        .font(ReceptorType.body)
        .foregroundStyle(ReceptorPalette.text)
        .disclosureGroupStyle(.openingRow)
    }
}
