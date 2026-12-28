import CoreGraphics
import CoreText
import Foundation
import ImageIO
import ReceptorCore
import UniformTypeIdentifiers

final class CoreGraphicsPhotoSheetRenderer: Sendable {
    static func bitmap(width: Int, height: Int) -> CGContext? {
        guard let space = CGColorSpace(name: CGColorSpace.sRGB) else { return nil }
        return CGContext(
            data: nil, width: width, height: height, bitsPerComponent: 8, bytesPerRow: 0,
            space: space, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
        )
    }

    static func orient(_ image: CGImage, orientation: CGImagePropertyOrientation, maxPx: Int) -> CGImage? {
        guard maxPx > 0, image.width > 0, image.height > 0 else { return nil }
        let longest = max(image.width, image.height)
        if orientation == .up && longest <= maxPx { return image }
        let scale = min(1, Double(maxPx) / Double(longest))
        let w = max(1, Int(Double(image.width) * scale))
        let h = max(1, Int(Double(image.height) * scale))
        let swapsAxes: Bool
        switch orientation {
        case .left, .right, .leftMirrored, .rightMirrored: swapsAxes = true
        default: swapsAxes = false
        }
        guard let context = bitmap(width: swapsAxes ? h : w, height: swapsAxes ? w : h) else { return nil }
        context.interpolationQuality = .high
        context.translateBy(x: CGFloat(context.width) / 2, y: CGFloat(context.height) / 2)
        switch orientation {
        case .up, .upMirrored: break
        case .down, .downMirrored: context.rotate(by: .pi)
        case .left, .leftMirrored: context.rotate(by: .pi / 2)
        case .right, .rightMirrored: context.rotate(by: -.pi / 2)
        @unknown default: return nil
        }
        switch orientation {
        case .upMirrored, .downMirrored, .leftMirrored, .rightMirrored: context.scaleBy(x: -1, y: 1)
        default: break
        }
        let size = CGSize(width: w, height: h)
        context.draw(image, in: CGRect(x: -size.width / 2, y: -size.height / 2, width: size.width, height: size.height))
        return context.makeImage()
    }
}

final class PhotoSheetCanvas {
    static let failure = Reasons.fail(.failed, "Couldn't build the contact sheet.")
    private let grid: ContactSheetGrid
    private let context: CGContext
    private let font: CTFont

    init(grid: ContactSheetGrid) throws {
        guard let context = CoreGraphicsPhotoSheetRenderer.bitmap(width: grid.widthPx, height: grid.heightPx) else {
            throw Self.failure
        }
        self.grid = grid
        self.context = context
        font = CTFontCreateWithName("Helvetica-Bold" as CFString, CGFloat(grid.badgeFontSizePx), nil)
        context.interpolationQuality = .high
        context.setFillColor(CGColor(srgbRed: 0.08, green: 0.08, blue: 0.09, alpha: 1))
        context.fill(CGRect(x: 0, y: 0, width: grid.widthPx, height: grid.heightPx))
        context.setFillColor(CGColor(srgbRed: 0.14, green: 0.14, blue: 0.16, alpha: 1))
        for cell in grid.cells { context.fill(bounds(cell.rect)) }
    }

    private func bounds(_ rect: SheetRect) -> CGRect {
        CGRect(x: rect.left, y: grid.heightPx - rect.top - rect.height, width: rect.width, height: rect.height)
    }

    func drawPhoto(_ image: CGImage, orientation: CGImagePropertyOrientation, in cell: SheetCell) -> Bool {
        autoreleasepool {
            guard let upright = CoreGraphicsPhotoSheetRenderer.orient(image, orientation: orientation, maxPx: cell.rect.width) else {
                return false
            }
            let fit = ContactSheetLayout.fitInsideCell(srcWidth: upright.width, srcHeight: upright.height, cell: cell.rect)
            context.draw(upright, in: bounds(fit))
            return true
        }
    }

    func drawBadge(number: Int, in cell: SheetCell) throws {
        let attributes: [CFString: Any] = [
            kCTFontAttributeName: font,
            kCTForegroundColorAttributeName: CGColor(gray: 1, alpha: 1)
        ]
        guard let text = CFAttributedStringCreate(nil, String(number) as CFString, attributes as CFDictionary) else { throw Self.failure }
        let line = CTLineCreateWithAttributedString(text)
        var ascent: CGFloat = 0
        var descent: CGFloat = 0
        let width = CGFloat(CTLineGetTypographicBounds(line, &ascent, &descent, nil))
        let inset = CGFloat(max(6, cell.rect.width / 48))
        let height = ceil(ascent + descent) + 2 * inset
        let rect = bounds(cell.rect)
        let pill = CGRect(
            x: rect.minX + inset, y: rect.maxY - inset - height,
            width: max(height, ceil(width) + 4 * inset), height: height
        )
        context.setFillColor(CGColor(gray: 0, alpha: 0.78))
        context.addPath(CGPath(roundedRect: pill, cornerWidth: height / 2, cornerHeight: height / 2, transform: nil))
        context.fillPath()
        context.textMatrix = .identity
        context.textPosition = CGPoint(x: pill.midX - width / 2, y: pill.midY - (ascent - descent) / 2)
        CTLineDraw(line, context)
    }

    func encodeJpeg(quality: Double = 0.85) -> Data? {
        let data = NSMutableData()
        guard let image = context.makeImage(),
              let destination = CGImageDestinationCreateWithData(data, UTType.jpeg.identifier as CFString, 1, nil) else {
            return nil
        }
        CGImageDestinationAddImage(destination, image, [kCGImageDestinationLossyCompressionQuality: quality] as CFDictionary)
        guard CGImageDestinationFinalize(destination) else { return nil }
        return data as Data
    }
}
