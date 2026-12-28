import Foundation
import ImageIO
import Photos
import ReceptorCore
import UIKit

enum PhotoPersistentChangeBatch: Sendable, Equatable {
    case changes(PhotoLibraryChanges, latestTokenData: Data)
    case tokenExpired(latestTokenData: Data?)
    case unavailable
}

enum PhotoLoadedImage: @unchecked Sendable {
    case image(CGImage, orientation: CGImagePropertyOrientation)
    case inCloud, previewUnavailable, temporaryFailure, unreadable, cancelled
}

protocol PhotoSearchLibraryAccessing: IosAccessSource, Sendable {
    func listAssets(albumId: String?, sinceMs: Int64?, untilMs: Int64?, limit: Int?) -> [PhotoLibraryAsset]?
    func listAllImageAssets() -> [PhotoLibraryAsset]
    func listImageAssets(ids: Set<String>) -> [String: PhotoLibraryAsset]
    func listPermittedIds(among ids: Set<String>) -> Set<String>
    func readCurrentChangeTokenData() -> Data?
    func fetchPersistentChanges(since tokenData: Data) -> PhotoPersistentChangeBatch
    func loadSheetThumbnail(id: String, maxPx: Int) async -> PhotoLoadedImage
    func loadLocalPreview(id: String, maxPx: Int) async -> PhotoLoadedImage
    func loadFullImage(id: String, maxPx: Int, allowNetwork: Bool) async -> PhotoLoadedImage
}

final class SystemPhotoSearchLibrary: PhotoSearchLibraryAccessing, @unchecked Sendable {
    private let access = SystemPhotosSource()
    private static let creationDateKey = "creationDate"

    func findAccess() -> IosAccess { access.findAccess() }
    func askAccess() async -> IosAccess { await access.askAccess() }

    func listAssets(albumId: String?, sinceMs: Int64?, untilMs: Int64?, limit: Int?) -> [PhotoLibraryAsset]? {
        let options = PHFetchOptions()
        if let limit { options.fetchLimit = limit }
        options.sortDescriptors = [NSSortDescriptor(key: Self.creationDateKey, ascending: false)]
        var predicates: [NSPredicate] = []
        if let sinceMs {
            predicates.append(NSPredicate(format: "%K >= %@", Self.creationDateKey, CommandTime.toDate(sinceMs) as NSDate))
        }
        if let untilMs {
            predicates.append(NSPredicate(format: "%K <= %@", Self.creationDateKey, CommandTime.toDate(untilMs) as NSDate))
        }
        if !predicates.isEmpty { options.predicate = NSCompoundPredicate(andPredicateWithSubpredicates: predicates) }
        if let albumId {
            guard let album = PHAssetCollection.fetchAssetCollections(withLocalIdentifiers: [albumId], options: nil).firstObject else {
                return nil
            }
            return Self.listPhotos(PHAsset.fetchAssets(in: album, options: options))
        }
        return Self.listPhotos(PHAsset.fetchAssets(with: options))
    }

    func listAllImageAssets() -> [PhotoLibraryAsset] {
        Self.listPhotos(PHAsset.fetchAssets(with: .image, options: nil))
    }

    func listImageAssets(ids: Set<String>) -> [String: PhotoLibraryAsset] {
        guard !ids.isEmpty else { return [:] }
        let assets = Self.listPhotos(PHAsset.fetchAssets(withLocalIdentifiers: Array(ids), options: nil))
        return Dictionary(uniqueKeysWithValues: assets.filter(\.isImage).map { ($0.id, $0) })
    }

    func listPermittedIds(among ids: Set<String>) -> Set<String> {
        guard !ids.isEmpty else { return [] }
        let result = PHAsset.fetchAssets(withLocalIdentifiers: Array(ids), options: nil)
        return Set((0..<result.count).map { result.object(at: $0).localIdentifier })
    }

    private static func listPhotos(_ assets: PHFetchResult<PHAsset>) -> [PhotoLibraryAsset] {
        (0..<assets.count).map { index in
            let asset = assets.object(at: index)
            let kind: PhotoSearchAssetKind = switch asset.mediaType {
            case .image: asset.mediaSubtypes.contains(.photoLive) ? .live : .photo
            case .video: .video
            default: .other
            }
            return PhotoLibraryAsset(
                id: asset.localIdentifier, takenAtMs: asset.creationDate.map(CommandTime.toMs),
                modifiedMs: asset.modificationDate.map(CommandTime.toMs), width: asset.pixelWidth,
                height: asset.pixelHeight, kind: kind, isFavourite: asset.isFavorite
            )
        }
    }

    func readCurrentChangeTokenData() -> Data? {
        do {
            return try NSKeyedArchiver.archivedData(withRootObject: PHPhotoLibrary.shared().currentChangeToken, requiringSecureCoding: true)
        } catch {
            PhotoSearchLog.record(.tokenUnavailable)
            return nil
        }
    }

    func fetchPersistentChanges(since tokenData: Data) -> PhotoPersistentChangeBatch {
        do {
            guard let token = try NSKeyedUnarchiver.unarchivedObject(ofClass: PHPersistentChangeToken.self, from: tokenData) else {
                PhotoSearchLog.record(.tokenUnavailable)
                return .unavailable
            }
            var latest = token
            var inserted = Set<String>()
            var updated = Set<String>()
            var deleted = Set<String>()
            for change in try PHPhotoLibrary.shared().fetchPersistentChanges(since: token) {
                let details = try change.changeDetails(for: .asset)
                deleted.subtract(details.insertedLocalIdentifiers)
                inserted.formUnion(details.insertedLocalIdentifiers)
                updated.formUnion(details.updatedLocalIdentifiers)
                deleted.formUnion(details.deletedLocalIdentifiers)
                latest = change.changeToken
            }
            let changes = PhotoLibraryChanges(
                insertedIds: inserted.subtracting(deleted), updatedIds: updated.subtracting(deleted), deletedIds: deleted
            )
            let data = try NSKeyedArchiver.archivedData(withRootObject: latest, requiringSecureCoding: true)
            return .changes(changes, latestTokenData: data)
        } catch let error as PHPhotosError where error.code == .persistentChangeTokenExpired {
            PhotoSearchLog.record(.historyUnavailable, code: error.code.rawValue)
            return .tokenExpired(latestTokenData: readCurrentChangeTokenData())
        } catch {
            PhotoSearchLog.record(.historyUnavailable, code: (error as NSError).code)
            return .unavailable
        }
    }
}
