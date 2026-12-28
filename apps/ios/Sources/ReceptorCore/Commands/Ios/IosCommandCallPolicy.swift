import Foundation
import ReceptorProtocol

extension IosCommandCall {
    public var ability: IosAbility? {
        guard command == .filesShare, let path = positionals.first else {
            return command.ability
        }
        return FilesShareSource.find(path).ability
    }

    public var gateTier: CommandTier {
        command == .filesShare ? .outbound : command.tier
    }

    public var msNeededAfterApproval: Int64 {
        switch command {
        case .camPhoto: CameraShot.msToTake
        case .batch: BatchRules.msToRun
        default: 0
        }
    }
}
