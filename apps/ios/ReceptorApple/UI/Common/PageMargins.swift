import CoreGraphics

struct PageMargins: Equatable {
    let leadingPt: CGFloat
    let trailingPt: CGFloat

    static let none = PageMargins(leadingPt: 0, trailingPt: 0)

    static func hasSideBar(leadingSafePt: CGFloat, trailingSafePt: CGFloat) -> Bool {
        leadingSafePt == 0 && trailingSafePt > 0
    }

    static func build(widthPt: CGFloat, leadingSafePt: CGFloat, trailingSafePt: CGFloat) -> PageMargins {
        let sparePt = max(0, widthPt - Dimens.readableWidth)
        guard hasSideBar(leadingSafePt: leadingSafePt, trailingSafePt: trailingSafePt) else {
            return PageMargins(leadingPt: sparePt / 2, trailingPt: sparePt / 2)
        }
        return PageMargins(leadingPt: 0, trailingPt: sparePt + Dimens.inset)
    }
}
