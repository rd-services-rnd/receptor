import SwiftUI

extension View {
    func homeDestinations(_ actions: HomeActions, open: @escaping (HomeRoute) -> Void) -> some View {
        navigationDestination(for: HomeRoute.self) { route in
            switch route {
            case .agent(let id): AgentView(agentId: id, open: open)
            case .mode(let id): ModePickerView(agentId: id)
            case .agentActivity(let id): AgentActivityView(agentId: id)
            case .ability(let ability): AbilityDetailView(ability: ability)
            case .reconnect(let id): ConnectView(reconnectingId: id)
            case .connect: ConnectView()
            case .signIn: ConnectView(startsWithSignIn: true)
            case .firstQuestion(let result): SignInConnectedView(result: result)
            case .settings: SettingsView()
            case .address: AddressView()
            case .health: HealthView()
            case .healthType(let type): HealthTypeView(type: type)
            }
        }
        .navigationDestination(for: ActivityRoute.self) { route in
            ActivityDetailView(seq: route.seq)
        }
    }
}
