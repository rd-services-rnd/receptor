import SwiftUI

struct PillLabelStyle: LabelStyle {
    var isIconTrailing = false

    func makeBody(configuration: Configuration) -> some View {
        HStack(spacing: Dimens.labelGap) {
            if isIconTrailing {
                configuration.title
                configuration.icon.imageScale(.small)
            } else {
                configuration.icon
                configuration.title
            }
        }
    }
}
