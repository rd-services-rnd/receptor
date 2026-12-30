import ReceptorCore
import SwiftUI

struct ConnectReconnectSteps: View {
    let app: ConnectApp
    let url: String

    var body: some View {
        let reconnect = app.buildReconnectSteps(deviceNoun: DeviceWord.noun)
        let link = app.reconnectLink
        if let link {
            ConnectLinkRow(link: link)
        }
        NumberedSteps(lines: reconnect.steps, isNumbered: reconnect.steps.count > 1)
        if let note = reconnect.note {
            Text(note)
                .font(ReceptorType.second)
                .foregroundStyle(ReceptorPalette.text2)
        }
        DisclosureGroup("Need the address?") {
            ConnectValue(value: url, copyTitle: AddressText.copyAddress, copyKind: link == nil ? .ink : .outline)
        }
        .font(ReceptorType.body)
        .foregroundStyle(ReceptorPalette.text)
        .disclosureGroupStyle(.openingRow)
    }
}
