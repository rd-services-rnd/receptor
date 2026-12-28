import CoreGraphics
import Foundation
import ImageIO
import ReceptorCore
import UniformTypeIdentifiers

struct RenderedImage: Sendable, Equatable {
    let data: Data
    let mimeType: String
    let width: Int
    let height: Int
    let sourceWidth: Int
    let sourceHeight: Int
}

enum ImageRenderFailure: Error, Sendable, Equatable {
    case undecodable
    case cropOutside(width: Int, height: Int)
}

enum ImageRender {
    static let jpegQuality = 0.85
    static let jpegMime = "image/jpeg"
    static let pngMime = "image/png"
    private static let signatures: [[UInt8]] = [
        [0x89, 0x50, 0x4e, 0x47],
        [0xff, 0xd8, 0xff],
        [0x47, 0x49, 0x46, 0x38],
        [0x42, 0x4d],
    ]
    private static let boxTypeOffset = 4
    private static let boxType = Array("ftyp".utf8)
    private static let riffType = Array("RIFF".utf8)
    private static let webpType = Array("WEBP".utf8)
    private static let webpTypeOffset = 8

    static func isImage(_ head: Data) -> Bool {
        let bytes = Array(head.prefix(16))
        if signatures.contains(where: { bytes.starts(with: $0) }) {
            return true
        }
        if bytes.count >= boxTypeOffset + boxType.count,
           Array(bytes[boxTypeOffset..<(boxTypeOffset + boxType.count)]) == boxType {
            return true
        }
        return bytes.starts(with: riffType) && bytes.count >= webpTypeOffset + webpType.count
            && Array(bytes[webpTypeOffset..<(webpTypeOffset + webpType.count)]) == webpType
    }

    static func render(_ source: Data, crop: ViewInput.Crop?, maxPx: Int, forceJpeg: Bool) throws -> RenderedImage {
        guard let imageSource = CGImageSourceCreateWithData(source as CFData, nil) else {
            throw ImageRenderFailure.undecodable
        }
        return try render(imageSource, crop: crop, maxPx: maxPx, forceJpeg: forceJpeg)
    }

    static func render(fileAt url: URL, crop: ViewInput.Crop?, maxPx: Int, forceJpeg: Bool) throws -> RenderedImage {
        guard let imageSource = CGImageSourceCreateWithURL(url as CFURL, nil) else {
            throw ImageRenderFailure.undecodable
        }
        return try render(imageSource, crop: crop, maxPx: maxPx, forceJpeg: forceJpeg)
    }

    private static func render(_ imageSource: CGImageSource, crop: ViewInput.Crop?, maxPx: Int, forceJpeg: Bool) throws -> RenderedImage {
        guard let sourceSize = findOrientedSize(imageSource) else {
            throw ImageRenderFailure.undecodable
        }
        let longSidePx = max(sourceSize.width, sourceSize.height)
        let decodePx = crop == nil ? min(maxPx, longSidePx) : longSidePx
        guard let oriented = createOriented(imageSource, maxPixelSize: decodePx) else {
            throw ImageRenderFailure.undecodable
        }
        let cropped = try applyCrop(oriented, crop: crop)
        let scaled = try scale(cropped, maxPx: maxPx)
        let isPng = !forceJpeg && (CGImageSourceGetType(imageSource) as String?) == UTType.png.identifier
        let mimeType = isPng ? pngMime : jpegMime
        return RenderedImage(
            data: try encode(scaled, type: isPng ? UTType.png : UTType.jpeg),
            mimeType: mimeType,
            width: scaled.width,
            height: scaled.height,
            sourceWidth: sourceSize.width,
            sourceHeight: sourceSize.height
        )
    }

    private static func findOrientedSize(_ source: CGImageSource) -> (width: Int, height: Int)? {
        guard let properties = CGImageSourceCopyPropertiesAtIndex(source, 0, nil) as? [CFString: Any],
              let width = properties[kCGImagePropertyPixelWidth] as? Int,
              let height = properties[kCGImagePropertyPixelHeight] as? Int
        else {
            return nil
        }
        let orientation = (properties[kCGImagePropertyOrientation] as? UInt32).flatMap(CGImagePropertyOrientation.init(rawValue:))
        return isQuarterTurn(orientation) ? (height, width) : (width, height)
    }

    private static func isQuarterTurn(_ orientation: CGImagePropertyOrientation?) -> Bool {
        switch orientation {
        case .leftMirrored, .right, .rightMirrored, .left: true
        default: false
        }
    }

    private static func createOriented(_ source: CGImageSource, maxPixelSize: Int) -> CGImage? {
        let options: [CFString: Any] = [
            kCGImageSourceCreateThumbnailFromImageAlways: true,
            kCGImageSourceCreateThumbnailWithTransform: true,
            kCGImageSourceShouldCacheImmediately: true,
            kCGImageSourceThumbnailMaxPixelSize: maxPixelSize,
        ]
        return CGImageSourceCreateThumbnailAtIndex(source, 0, options as CFDictionary)
    }

    private static func applyCrop(_ image: CGImage, crop: ViewInput.Crop?) throws -> CGImage {
        guard let crop else {
            return image
        }
        guard crop.isInside(imageWidth: image.width, imageHeight: image.height),
              let cropped = image.cropping(to: CGRect(x: crop.x, y: crop.y, width: crop.width, height: crop.height)) else {
            throw ImageRenderFailure.cropOutside(width: image.width, height: image.height)
        }
        return cropped
    }

    private static func scale(_ image: CGImage, maxPx: Int) throws -> CGImage {
        let longest = max(image.width, image.height)
        guard longest > maxPx else {
            return image
        }
        let ratio = Double(maxPx) / Double(longest)
        let width = max(1, Int((Double(image.width) * ratio).rounded()))
        let height = max(1, Int((Double(image.height) * ratio).rounded()))
        guard let context = CGContext(
            data: nil,
            width: width,
            height: height,
            bitsPerComponent: 8,
            bytesPerRow: 0,
            space: CGColorSpaceCreateDeviceRGB(),
            bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
        ) else {
            throw ImageRenderFailure.undecodable
        }
        context.interpolationQuality = .high
        context.draw(image, in: CGRect(x: 0, y: 0, width: width, height: height))
        guard let scaled = context.makeImage() else {
            throw ImageRenderFailure.undecodable
        }
        return scaled
    }

    static func encode(_ image: CGImage, type: UTType) throws -> Data {
        let output = NSMutableData()
        guard let destination = CGImageDestinationCreateWithData(output, type.identifier as CFString, 1, nil) else {
            throw ImageRenderFailure.undecodable
        }
        let properties = [kCGImageDestinationLossyCompressionQuality: jpegQuality] as CFDictionary
        CGImageDestinationAddImage(destination, image, properties)
        guard CGImageDestinationFinalize(destination) else {
            throw ImageRenderFailure.undecodable
        }
        return output as Data
    }
}
