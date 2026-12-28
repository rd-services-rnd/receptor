import SwiftUI

struct ReceptorMark: View {
    var size: CGFloat = 28

    var body: some View {
        Canvas { context, canvas in
            let scale = canvas.width / MarkGeometry.glyphSide
            let centre = CGPoint(x: canvas.width / 2, y: canvas.height / 2)
            var ring = Path()
            ring.addArc(
                center: centre,
                radius: MarkGeometry.ringRadius * scale,
                startAngle: .degrees(MarkGeometry.gapEndDegrees),
                endAngle: .degrees(MarkGeometry.gapStartDegrees + 360),
                clockwise: false
            )
            context.stroke(
                ring,
                with: .color(ReceptorPalette.text),
                style: StrokeStyle(lineWidth: MarkGeometry.stroke * scale, lineCap: .butt)
            )
            let dotCentre = CGPoint(
                x: centre.x + MarkGeometry.ringRadius * scale * cos(MarkGeometry.dotRadians),
                y: centre.y - MarkGeometry.ringRadius * scale * sin(MarkGeometry.dotRadians)
            )
            let dotRadius = MarkGeometry.dotRadius * scale
            context.fill(
                Path(ellipseIn: CGRect(
                    x: dotCentre.x - dotRadius,
                    y: dotCentre.y - dotRadius,
                    width: dotRadius * 2,
                    height: dotRadius * 2
                )),
                with: .color(ReceptorPalette.ok)
            )
        }
        .frame(width: size, height: size)
        .accessibilityHidden(true)
    }
}

enum MarkGeometry {
    static let glyphSide: CGFloat = 54
    static let ringRadius: CGFloat = 20
    static let stroke: CGFloat = 6
    static let dotRadius: CGFloat = 7
    static let gapDegrees: Double = 56
    static let dotDegrees: Double = 45
    static let gapStartDegrees: Double = -dotDegrees - gapDegrees / 2
    static let gapEndDegrees: Double = -dotDegrees + gapDegrees / 2
    static let dotRadians: CGFloat = CGFloat(dotDegrees) * .pi / 180
}
