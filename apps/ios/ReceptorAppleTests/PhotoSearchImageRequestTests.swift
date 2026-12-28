import CoreGraphics
import Foundation
import ImageIO
import Photos
import Synchronization
import Testing
import UIKit
@testable import Receptor

struct PhotoSearchImageRequestTests {
    enum CancellationPoint: Sendable, CaseIterable {
        case beforeStart, duringStart, afterStart
    }

    @Test(arguments: CancellationPoint.allCases)
    func cancellationStopsThePhotoKitRequest(point: CancellationPoint) async {
        let cancelled = Mutex<[PHImageRequestID]>([])
        let started = Mutex(false)
        let request = PhotoImageRequest { id in cancelled.withLock { $0.append(id) } }
        let task = Task {
            if point == .beforeStart { withUnsafeCurrentTask { $0?.cancel() } }
            return await request.load {
                started.withLock { $0 = true }
                if point == .duringStart { withUnsafeCurrentTask { $0?.cancel() } }
                return 17
            }
        }
        if point == .afterStart {
            while !request.hasRequestId { await Task.yield() }
            task.cancel()
        }
        guard case .cancelled = await task.value else {
            Issue.record("Expected cancellation")
            return
        }
        let didStart = started.withLock { $0 }
        let ids = cancelled.withLock { $0 }
        #expect(didStart == (point != .beforeStart))
        #expect(ids == (point == .beforeStart ? [] : [17]))
    }

    @Test func localSheetImagesSurviveDegradationAndCloudWarningsUnlessCancelled() {
        var info: [AnyHashable: Any] = [
            PHImageResultIsDegradedKey: true, PHImageResultIsInCloudKey: true,
            PHImageErrorKey: NSError(domain: PHPhotosErrorDomain, code: PHPhotosError.networkAccessRequired.rawValue)
        ]
        #expect(PhotoImageRequest.findFailure(info, delivery: .sheetThumbnail) == nil)
        info[PHImageCancelledKey] = true
        guard case .cancelled? = PhotoImageRequest.findFailure(info, delivery: .sheetThumbnail) else {
            Issue.record("Cancellation takes priority over a local thumbnail")
            return
        }
    }

    @Test func synchronousDeliveryWinsWithoutCancellingOrAcceptingAnotherAnswer() async throws {
        let context = try #require(CoreGraphicsPhotoSheetRenderer.bitmap(width: 2, height: 2))
        let image = try #require(context.makeImage())
        let request = PhotoImageRequest { _ in Issue.record("Cancelled a finished request") }
        let result = await request.load {
            request.finish(.image(image, orientation: .up))
            request.finish(.cancelled)
            return 17
        }
        request.finish(.cancelled)
        guard case .image(let delivered, _) = result else {
            Issue.record("Lost the first answer")
            return
        }
        #expect(delivered === image)
    }

    @Test func cloudRequiresAnExplicitIndicatorOrNetworkAccessError() {
        let network = NSError(domain: PHPhotosErrorDomain, code: 3164)
        let nested = NSError(domain: "wrapper", code: 1, userInfo: [NSUnderlyingErrorKey: network])
        let cases: [[AnyHashable: Any]] = [
            [PHImageResultIsInCloudKey: true], [PHImageErrorKey: network], [PHImageErrorKey: nested]
        ]
        for info in cases {
            guard case .inCloud? = PhotoImageRequest.findFailure(info, delivery: .missing) else {
                Issue.record("Expected an iCloud skip")
                continue
            }
        }
    }

    @Test func missingDataAndOtherErrorsAreTemporaryUnlessCancelled() {
        let error = NSError(domain: PHPhotosErrorDomain, code: PHPhotosError.internalError.rawValue)
        let cases: [[AnyHashable: Any]] = [
            [:], [PHImageErrorKey: error], [PHImageErrorKey: NSError(domain: "other", code: 3164)]
        ]
        for info in cases {
            guard case .temporaryFailure? = PhotoImageRequest.findFailure(info, delivery: .missing) else {
                Issue.record("Expected a temporary failure")
                continue
            }
        }
        let cancelled = [PHImageCancelledKey: true, PHImageResultIsInCloudKey: true]
        guard case .cancelled? = PhotoImageRequest.findFailure(cancelled, delivery: .missing) else {
            Issue.record("Cancellation takes priority")
            return
        }
    }

    @Test func unusablePreviewsOnlyCountAsCloudWithAnIndicator() {
        for (width, degraded) in [(512, true), (64, false)] {
            let preview = PhotoImageRequest.Delivery.preview(width: width, height: width, assetWidth: 1024, assetHeight: 1024)
            var info = [PHImageResultIsDegradedKey: degraded]
            guard case .previewUnavailable? = PhotoImageRequest.findFailure(info, delivery: preview) else {
                Issue.record("Expected an unavailable local preview")
                continue
            }
            info[PHImageResultIsInCloudKey] = true
            guard case .inCloud? = PhotoImageRequest.findFailure(info, delivery: preview) else {
                Issue.record("Expected an iCloud skip")
                continue
            }
        }
    }

    @Test func mixedSkipsKeepCloudCoverageAndRetryTemporaryWorkSoon() {
        let outcome = PhotoAnalysisOutcome.analyzed(
            labels: nil, recognizedText: nil, labelsSkipped: .temporaryFailure, textSkipped: .inCloud
        )
        #expect(outcome.isInCloud)
        #expect(!outcome.isWaitingOnCloudOrPreview)
    }

    @Test func fullImageDecodeEnforcesSizeLimitCancellationAndDownscales() async throws {
        let context = try #require(CoreGraphicsPhotoSheetRenderer.bitmap(width: 64, height: 32))
        let image = try #require(context.makeImage())
        let jpeg = try #require(UIImage(cgImage: image).jpegData(compressionQuality: 0.9))
        let wait = PhotoKitImageWait<PhotoRawImage>(cancelled: .failed(.cancelled)) { _ in Issue.record("Cancelled a finished wait") }
        let delivered = await wait.load {
            wait.finish(.data(jpeg))
            wait.finish(.failed(.temporaryFailure))
            return 21
        }
        guard case .data(let raw) = delivered else {
            Issue.record("Expected raw image bytes")
            return
        }
        @MainActor func decodeFromMain(_ data: Data, maxPx: Int) async -> PhotoLoadedImage {
            await SystemPhotoSearchLibrary.decodeFullImageOffMain(data, maxPx: maxPx)
        }
        guard case .image(let decoded, let orientation) = await decodeFromMain(raw, maxPx: 16) else {
            Issue.record("Expected a decoded image")
            return
        }
        #expect(decoded.width == 16)
        #expect(decoded.height == 8)
        #expect(orientation == .up)
        guard case .unreadable = await decodeFromMain(Data("bad".utf8), maxPx: 16) else {
            Issue.record("Expected corrupt data to be unreadable")
            return
        }
        let oversized = Data(count: SystemPhotoSearchLibrary.maxSourceBytes + 1)
        guard case .unreadable = await decodeFromMain(oversized, maxPx: 16) else {
            Issue.record("Expected oversized data to be unreadable")
            return
        }
        let cancelled = Task {
            withUnsafeCurrentTask { $0?.cancel() }
            return await SystemPhotoSearchLibrary.decodeFullImageOffMain(raw, maxPx: 16)
        }
        guard case .cancelled = await cancelled.value else {
            Issue.record("Expected cancelled decode")
            return
        }
    }
}
