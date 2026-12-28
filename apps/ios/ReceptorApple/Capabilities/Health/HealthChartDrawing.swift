import CoreGraphics
import Foundation
import ReceptorCore
import SwiftUI
import UIKit

struct HealthChartImage: Sendable, Equatable {
    let png: Data
    let widthPx: Int
    let heightPx: Int
}

protocol HealthChartDrawing: Sendable {
    @MainActor
    func draw(_ summary: HealthSummary, zone: TimeZone, locale: Locale) -> HealthChartImage?
}

struct SystemHealthChartDrawing: HealthChartDrawing {
    static let scale: CGFloat = 2
    private static let bitsPerChannel = 8

    @MainActor
    func draw(_ summary: HealthSummary, zone: TimeZone, locale: Locale) -> HealthChartImage? {
        let renderer = ImageRenderer(content: HealthChartPicture(summary: summary, zone: zone, locale: locale))
        renderer.isOpaque = true
        var image: HealthChartImage?
        renderer.render(rasterizationScale: Self.scale) { size, drawContent in
            image = Self.buildImage(size: size, drawContent: drawContent)
        }
        if image == nil {
            AppLog.record(.healthChartBlank)
        }
        return image
    }

    private static func buildImage(size: CGSize, drawContent: (CGContext) -> Void) -> HealthChartImage? {
        let width = Int(size.width * scale)
        let height = Int(size.height * scale)
        guard width > 0, height > 0, let space = CGColorSpace(name: CGColorSpace.sRGB), let context = CGContext(
            data: nil,
            width: width,
            height: height,
            bitsPerComponent: bitsPerChannel,
            bytesPerRow: width * HealthChartPixels.bytesPerPixel,
            space: space,
            bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
        ) else {
            return nil
        }
        context.scaleBy(x: scale, y: scale)
        drawContent(context)
        guard hasSeries(context), let picture = context.makeImage(), let png = UIImage(cgImage: picture).pngData() else {
            return nil
        }
        return HealthChartImage(png: png, widthPx: width, heightPx: height)
    }

    private static func hasSeries(_ context: CGContext) -> Bool {
        guard let pixels = context.data else {
            return false
        }
        return HealthChartPixels.hasSeries(UnsafeRawBufferPointer(start: pixels, count: context.bytesPerRow * context.height))
    }
}
