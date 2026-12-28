import Foundation
import ImageIO
import Photos
import ReceptorCore
import Synchronization
import UIKit

final class PhotoKitImageWait<Value: Sendable>: Sendable {
    private struct State {
        var answer: (@Sendable (Value) -> Void)?
        var id: PHImageRequestID?
        var isCancelled = false
        var isFinished = false
    }

    private let state = Mutex(State())
    private let cancelledValue: Value
    private let cancelImageRequest: @Sendable (PHImageRequestID) -> Void

    init(
        cancelled: Value,
        cancelImageRequest: @escaping @Sendable (PHImageRequestID) -> Void = { PHImageManager.default().cancelImageRequest($0) }
    ) {
        self.cancelledValue = cancelled
        self.cancelImageRequest = cancelImageRequest
    }

    var hasRequestId: Bool { state.withLock { $0.id != nil } }

    func load(_ start: () -> PHImageRequestID) async -> Value {
        await withTaskCancellationHandler {
            await FirstAnswer.wait { answer in
                let alreadyCancelled = state.withLock {
                    guard !$0.isCancelled else { return true }
                    $0.answer = answer
                    return false
                }
                if alreadyCancelled {
                    answer(cancelledValue)
                    return
                }
                let id = start()
                let shouldCancel = state.withLock {
                    $0.id = id
                    return $0.isCancelled
                }
                if shouldCancel { cancelImageRequest(id) }
            }
        } onCancel: {
            self.finish(cancelledValue, isCancel: true)
        }
    }

    func finish(_ result: Value, isCancel: Bool = false) {
        let pending = state.withLock { state -> State? in
            guard !state.isFinished else { return nil }
            state.isFinished = true
            if isCancel { state.isCancelled = true }
            defer { state.answer = nil }
            return state
        }
        guard let pending else { return }
        if pending.isCancelled, let id = pending.id { cancelImageRequest(id) }
        pending.answer?(result)
    }
}

enum PhotoRawImage: Sendable {
    case data(Data)
    case failed(PhotoLoadedImage)
}

final class PhotoImageRequest: Sendable {
    enum Delivery {
        case missing, sheetThumbnail
        case preview(width: Int, height: Int, assetWidth: Int, assetHeight: Int)
        case fullImage
    }

    static func findFailure(_ info: [AnyHashable: Any]?, delivery: Delivery) -> PhotoLoadedImage? {
        if (info?[PHImageCancelledKey] as? NSNumber)?.boolValue == true { return .cancelled }
        if case .sheetThumbnail = delivery { return nil }
        let error = info?[PHImageErrorKey] as? NSError
        let isCloud = (info?[PHImageResultIsInCloudKey] as? NSNumber)?.boolValue == true
            || error.map(isNetworkAccessRequired) == true
        if let error {
            PhotoSearchLog.record(.imageUnavailable, code: error.code)
            return isCloud ? .inCloud : .temporaryFailure
        }
        switch delivery {
        case .missing: return isCloud ? .inCloud : .temporaryFailure
        case .fullImage, .sheetThumbnail: return nil
        case .preview(let width, let height, let assetWidth, let assetHeight):
            let usable = PhotoImageQuality.isUsableForLabelling(
                imageWidth: width, imageHeight: height, assetWidth: assetWidth, assetHeight: assetHeight,
                isDegraded: (info?[PHImageResultIsDegradedKey] as? NSNumber)?.boolValue == true
            )
            return usable ? nil : (isCloud ? .inCloud : .previewUnavailable)
        }
    }

    static func isNetworkAccessRequired(_ error: NSError) -> Bool {
        var current: NSError? = error
        var seen = Set<ObjectIdentifier>()
        while let cause = current, seen.insert(ObjectIdentifier(cause)).inserted {
            if cause.domain == PHPhotosErrorDomain, cause.code == PHPhotosError.networkAccessRequired.rawValue { return true }
            current = cause.userInfo[NSUnderlyingErrorKey] as? NSError
        }
        return false
    }

    private let wait: PhotoKitImageWait<PhotoLoadedImage>

    init(cancelImageRequest: @escaping @Sendable (PHImageRequestID) -> Void = { PHImageManager.default().cancelImageRequest($0) }) {
        wait = PhotoKitImageWait(cancelled: .cancelled, cancelImageRequest: cancelImageRequest)
    }

    var hasRequestId: Bool { wait.hasRequestId }

    func load(_ start: () -> PHImageRequestID) async -> PhotoLoadedImage {
        await wait.load(start)
    }

    func finish(_ result: PhotoLoadedImage) {
        let isCancel: Bool
        if case .cancelled = result { isCancel = true } else { isCancel = false }
        wait.finish(result, isCancel: isCancel)
    }
}

extension SystemPhotoSearchLibrary {
    static let maxSourceBytes = 64_000_000

    func loadLocalPreview(id: String, maxPx: Int) async -> PhotoLoadedImage {
        guard let asset = Self.findImage(id) else { return .temporaryFailure }
        return await loadThumbnail(asset, maxPx: maxPx, forSheet: false)
    }

    func loadSheetThumbnail(id: String, maxPx: Int) async -> PhotoLoadedImage {
        guard let asset = PHAsset.fetchAssets(withLocalIdentifiers: [id], options: nil).firstObject else {
            return .temporaryFailure
        }
        return await loadThumbnail(asset, maxPx: maxPx, forSheet: true)
    }

    private func loadThumbnail(_ asset: PHAsset, maxPx: Int, forSheet: Bool) async -> PhotoLoadedImage {
        let request = PhotoImageRequest()
        let options = Self.options(allowNetwork: false)
        options.resizeMode = .fast
        let size = CGSize(width: maxPx, height: maxPx)
        let width = asset.pixelWidth
        let height = asset.pixelHeight
        return await request.load {
            PHImageManager.default().requestImage(for: asset, targetSize: size, contentMode: .aspectFit, options: options) { image, info in
                guard let image, let cg = image.cgImage, cg.width > 0, cg.height > 0 else {
                    return request.finish(PhotoImageRequest.findFailure(info, delivery: .missing) ?? .temporaryFailure)
                }
                let preview = PhotoImageRequest.Delivery.preview(width: cg.width, height: cg.height, assetWidth: width, assetHeight: height)
                if let result = PhotoImageRequest.findFailure(info, delivery: forSheet ? .sheetThumbnail : preview) { return request.finish(result) }
                request.finish(.image(cg, orientation: Self.toOrientation(image.imageOrientation)))
            }
        }
    }

    func loadFullImage(id: String, maxPx: Int, allowNetwork: Bool) async -> PhotoLoadedImage {
        guard let asset = Self.findImage(id) else { return .temporaryFailure }
        let wait = PhotoKitImageWait<PhotoRawImage>(cancelled: .failed(.cancelled))
        let options = Self.options(allowNetwork: allowNetwork)
        let raw = await wait.load {
            PHImageManager.default().requestImageDataAndOrientation(for: asset, options: options) { data, _, _, info in
                if let result = PhotoImageRequest.findFailure(info, delivery: data == nil ? .missing : .fullImage) {
                    return wait.finish(.failed(result))
                }
                guard let data else { return wait.finish(.failed(.temporaryFailure)) }
                wait.finish(.data(data))
            }
        }
        switch raw {
        case .failed(let failure): return failure
        case .data(let data): return await Self.decodeFullImageOffMain(data, maxPx: maxPx)
        }
    }

    static func decodeFullImageOffMain(_ data: Data, maxPx: Int) async -> PhotoLoadedImage {
        guard !Task.isCancelled else { return .cancelled }
        let task = Task.detached(priority: .utility) {
            guard !Task.isCancelled else { return PhotoLoadedImage.cancelled }
            return autoreleasepool { decode(data, maxPx: maxPx) }
        }
        return await withTaskCancellationHandler { await task.value } onCancel: { task.cancel() }
    }

    private static func findImage(_ id: String) -> PHAsset? {
        guard let asset = PHAsset.fetchAssets(withLocalIdentifiers: [id], options: nil).firstObject,
              asset.mediaType == .image else { return nil }
        return asset
    }

    private static func options(allowNetwork: Bool) -> PHImageRequestOptions {
        let options = PHImageRequestOptions()
        options.deliveryMode = .highQualityFormat
        options.version = .current
        options.isNetworkAccessAllowed = allowNetwork
        return options
    }

    private static func decode(_ data: Data, maxPx: Int) -> PhotoLoadedImage {
        let options: [CFString: Any] = [
            kCGImageSourceCreateThumbnailFromImageAlways: true,
            kCGImageSourceThumbnailMaxPixelSize: maxPx,
            kCGImageSourceCreateThumbnailWithTransform: true,
            kCGImageSourceShouldCacheImmediately: true
        ]
        guard data.count <= maxSourceBytes, let source = CGImageSourceCreateWithData(data as CFData, nil),
              let image = CGImageSourceCreateThumbnailAtIndex(source, 0, options as CFDictionary) else { return .unreadable }
        return .image(image, orientation: .up)
    }

    private static func toOrientation(_ orientation: UIImage.Orientation) -> CGImagePropertyOrientation {
        switch orientation {
        case .up: .up
        case .down: .down
        case .left: .left
        case .right: .right
        case .upMirrored: .upMirrored
        case .downMirrored: .downMirrored
        case .leftMirrored: .leftMirrored
        case .rightMirrored: .rightMirrored
        @unknown default: .up
        }
    }
}
