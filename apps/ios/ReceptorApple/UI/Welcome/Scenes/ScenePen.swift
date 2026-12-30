import SwiftUI

struct ScenePen {
    static let sizePt = CGSize(width: 160, height: 84)
    private let context: GraphicsContext

    init(_ context: GraphicsContext, canvas: CGSize) {
        var scaled = context
        scaled.scaleBy(x: canvas.width / Self.sizePt.width, y: canvas.height / Self.sizePt.height)
        self.context = scaled
    }

    private init(scaled context: GraphicsContext) {
        self.context = context
    }

    func moved(x: CGFloat, y: CGFloat) -> ScenePen {
        var shifted = context
        shifted.translateBy(x: x, y: y)
        return ScenePen(scaled: shifted)
    }

    func clipped(to rect: CGRect, radius: CGFloat) -> ScenePen {
        var inside = context
        inside.clip(to: Path(roundedRect: rect, cornerRadius: radius))
        return ScenePen(scaled: inside)
    }

    func box(_ x: CGFloat, _ y: CGFloat, _ width: CGFloat, _ height: CGFloat, radius: CGFloat = 0, _ colour: Color) {
        let rect = CGRect(x: x, y: y, width: width, height: height)
        context.fill(Path(roundedRect: rect, cornerRadius: radius), with: .color(colour))
    }

    func oval(_ x: CGFloat, _ y: CGFloat, _ width: CGFloat, _ height: CGFloat, _ colour: Color) {
        context.fill(Path(ellipseIn: CGRect(x: x, y: y, width: width, height: height)), with: .color(colour))
    }

    func shape(_ points: [CGPoint], _ colour: Color) {
        var path = Path()
        path.addLines(points)
        path.closeSubpath()
        context.fill(path, with: .color(colour))
    }

    func curve(_ start: CGPoint, _ bend: CGPoint, _ end: CGPoint, width: CGFloat, _ colour: Color) {
        var path = Path()
        path.move(to: start)
        path.addQuadCurve(to: end, control: bend)
        context.stroke(path, with: .color(colour), style: StrokeStyle(lineWidth: width, lineCap: .round))
    }

    func trail(_ left: [CGPoint], _ right: [CGPoint], _ colour: Color) {
        guard left.count == 3, right.count == 3 else {
            return
        }
        var path = Path()
        path.move(to: left[0])
        path.addQuadCurve(to: left[2], control: left[1])
        path.addLine(to: right[2])
        path.addQuadCurve(to: right[0], control: right[1])
        path.closeSubpath()
        context.fill(path, with: .color(colour))
    }

    func grid(_ x: CGFloat, _ y: CGFloat, columns: Int, rows: Int, step: CGFloat, side: CGFloat, _ colour: Color) {
        for row in 0..<rows {
            for column in 0..<columns {
                box(x + CGFloat(column) * step, y + CGFloat(row) * step, side, side, radius: 1, colour)
            }
        }
    }

    func footprint(_ x: CGFloat, _ y: CGFloat, turnedDegrees: Double, scale: CGFloat, _ colour: Color) {
        var turned = context
        turned.translateBy(x: x, y: y)
        turned.rotate(by: .degrees(turnedDegrees))
        turned.scaleBy(x: scale, y: scale)
        turned.fill(Path(ellipseIn: CGRect(x: -2.2, y: -5.5, width: 4.4, height: 7)), with: .color(colour))
        turned.fill(Path(ellipseIn: CGRect(x: -1.6, y: 2.2, width: 3.2, height: 3.4)), with: .color(colour))
    }
}

func at(_ x: CGFloat, _ y: CGFloat) -> CGPoint {
    CGPoint(x: x, y: y)
}
