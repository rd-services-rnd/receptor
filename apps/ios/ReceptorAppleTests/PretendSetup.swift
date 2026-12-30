import ReceptorCore

struct PretendSetup {
    let name: String
    var on: Set<IosAbility> = []
    var declined: [IosAbility] = []
    var photoAccess = IosAccess.granted

    static let all = [
        PretendSetup(name: "nothing_on"),
        PretendSetup(name: "calendar_declined", declined: [.calendar]),
        PretendSetup(name: "calendar_on", on: [.calendar]),
        PretendSetup(name: "photos_on", on: [.photos]),
        PretendSetup(name: "photos_chosen", on: [.photos], photoAccess: .limited),
        PretendSetup(name: "steps_on", on: [.motion]),
    ]

    func findAccess(_ ability: IosAbility) -> IosAccess {
        guard on.contains(ability) || ability == .files || ability == .shortcuts else {
            return .notAsked
        }
        return ability == .photos ? photoAccess : .granted
    }
}
