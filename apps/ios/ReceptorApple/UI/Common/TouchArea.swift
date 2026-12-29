import SwiftUI

struct TouchArea: Shape {
    let leastHeight: CGFloat

    func path(in rect: CGRect) -> Path {
        let missingHeight = max(0, leastHeight - rect.height)
        return Path(rect.insetBy(dx: 0, dy: -missingHeight / 2))
    }
}
