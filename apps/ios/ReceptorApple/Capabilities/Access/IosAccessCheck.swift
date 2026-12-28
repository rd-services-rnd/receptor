import Foundation
import ReceptorCore

enum IosAccessCheck {
    static func requireRead(_ ability: IosAbility, source: any IosAccessSource) async -> CommandFailure? {
        let access = await getAnswered(source)
        return access.canRead ? nil : buildFailure(ability, access: access)
    }

    static func requireChange(_ ability: IosAbility, source: any IosAccessSource) async -> CommandFailure? {
        let access = await getAnswered(source)
        return access.canChange ? nil : buildFailure(ability, access: access)
    }

    static func buildFailure(_ ability: IosAbility, access: IosAccess) -> CommandFailure {
        access.buildFailure(ability, ownerName: AppCommandRunner.ownerName)
    }

    private static func getAnswered(_ source: any IosAccessSource) async -> IosAccess {
        let access = source.findAccess()
        return access == .notAsked ? await source.askAccess() : access
    }
}
