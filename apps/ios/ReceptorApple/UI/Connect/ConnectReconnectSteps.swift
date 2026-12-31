import ReceptorCore
import SwiftUI

struct ConnectReconnectSteps: View {
    @Environment(AddPhoneModel.self) private var addPhone
    let app: ConnectApp
    let url: String
    let agentName: String?

    var body: some View {
        let reconnect = app.buildReconnectSteps(deviceNoun: DeviceWord.model, agentName: agentName)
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
        if let agents = addPhone.buildAgentsLink(for: app) {
            AiAppLinkButton(link: agents, identifier: ScreenIds.addPhoneOpenAgents)
        }
        DisclosureGroup("Need the address?") {
            ConnectValue(value: url, copyTitle: AddressText.copyAddress, copyKind: link == nil ? .ink : .outline)
        }
        .font(ReceptorType.body)
        .foregroundStyle(ReceptorPalette.text)
        .disclosureGroupStyle(.openingRow)
    }
}
