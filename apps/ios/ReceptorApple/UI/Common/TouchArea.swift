import SwiftUI

struct TouchArea: Shape {
    var leastHeight = Dimens.touch
    var sideGap: CGFloat = 0

    func path(in rect: CGRect) -> Path {
        let missingHeight = max(0, leastHeight - rect.height)
        return Path(rect.insetBy(dx: -sideGap, dy: -missingHeight / 2))
    }
}
