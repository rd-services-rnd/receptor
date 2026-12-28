import ReceptorCore
import SwiftUI

struct AbilityFooter: View {
    @Environment(OwnerModel.self) private var model
    @Environment(\.openAccess) private var openAccess
    @Environment(\.scenePhase) private var phase
    let text: String
    let ability: IosAbility
    let isOnPhone: Bool
    @State private var access: IosAccess?

    var body: some View {
        VStack(alignment: .leading, spacing: Dimens.labelGap) {
            Text(text)
            if isOnPhone, let note = AccessNote.find(ability, access: access, hasAskedBefore: openAccess?.hasAsked(ability) == true) {
                Text(note)
            }
        }
        .font(ReceptorType.second)
        .foregroundStyle(ReceptorPalette.text2)
        .task(id: phase) {
            if phase == .active {
                access = await model.accessAsker.findAccess(ability)
            }
        }
    }
}

enum AccessNote {
    static let locationAsksAgain = "iOS asks you again when an agent next needs your location."

    static func find(_ ability: IosAbility, access: IosAccess?, hasAskedBefore: Bool) -> String? {
        switch (ability, access) {
        case (.contacts, .limited): buildLimited("contacts")
        case (.photos, .limited): buildLimited("photos")
        case (.location, .notAsked) where hasAskedBefore: locationAsksAgain
        default: nil
        }
    }

    private static func buildLimited(_ items: String) -> String {
        "iOS shares only the \(items) you chose. Change this in Settings."
    }
}
