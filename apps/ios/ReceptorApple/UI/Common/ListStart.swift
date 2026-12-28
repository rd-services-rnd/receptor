import CoreGraphics

enum ListStart {
    case card
    case bareRow

    var topMarginPt: CGFloat? {
        switch self {
        case .card: nil
        case .bareRow: Dimens.bareListTop
        }
    }
}
