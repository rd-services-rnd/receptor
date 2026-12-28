import SwiftUI

struct EqualWidthRow: Layout {
    let spacingPt: CGFloat

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let widthPt = proposal.width ?? findWidestRowPt(subviews)
        let cell = ProposedViewSize(width: findCellPt(widthPt, count: subviews.count), height: proposal.height)
        return CGSize(width: widthPt, height: subviews.map { $0.sizeThatFits(cell).height }.max() ?? 0)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        let cellPt = findCellPt(bounds.width, count: subviews.count)
        for (index, subview) in subviews.enumerated() {
            subview.place(
                at: CGPoint(x: bounds.minX + CGFloat(index) * (cellPt + spacingPt), y: bounds.minY),
                proposal: ProposedViewSize(width: cellPt, height: bounds.height)
            )
        }
    }

    private func findWidestRowPt(_ subviews: Subviews) -> CGFloat {
        let widestPt = subviews.map { $0.sizeThatFits(.unspecified).width }.max() ?? 0
        return widestPt * CGFloat(subviews.count) + findGapsPt(count: subviews.count)
    }

    private func findCellPt(_ widthPt: CGFloat, count: Int) -> CGFloat {
        max(0, widthPt - findGapsPt(count: count)) / CGFloat(max(1, count))
    }

    private func findGapsPt(count: Int) -> CGFloat {
        spacingPt * CGFloat(max(0, count - 1))
    }
}
