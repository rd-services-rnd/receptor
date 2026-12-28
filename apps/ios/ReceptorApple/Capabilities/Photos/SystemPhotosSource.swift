import Foundation
import ReceptorCore
import Photos

final class SystemPhotosSource: PhotosSource, @unchecked Sendable {
    private static let creationDateKey = "creationDate"

    func findAccess() -> IosAccess {
        switch PHPhotoLibrary.authorizationStatus(for: .readWrite) {
        case .notDetermined: .notAsked
        case .restricted: .restricted
        case .denied: .denied
        case .limited: .limited
        case .authorized: .granted
        @unknown default: .denied
        }
    }

    func askAccess() async -> IosAccess {
        _ = await PHPhotoLibrary.requestAuthorization(for: .readWrite)
        return findAccess()
    }

    func listAlbums() -> [PhotoAlbum] {
        let kinds: [(PHAssetCollectionType, PhotoAlbumKind)] = [(.album, .album), (.smartAlbum, .smart)]
        return kinds.flatMap { type, kind in
            var albums: [PhotoAlbum] = []
            PHAssetCollection.fetchAssetCollections(with: type, subtype: .any, options: nil).enumerateObjects { collection, _, _ in
                let count = PHAsset.fetchAssets(in: collection, options: nil).count
                albums.append(PhotoAlbum(id: collection.localIdentifier, title: collection.localizedTitle ?? "", count: count, kind: kind))
            }
            return albums
        }
    }

    func search(_ query: PhotoQuery) -> [PhotoAsset]? {
        let options = PHFetchOptions()
        options.sortDescriptors = [NSSortDescriptor(key: Self.creationDateKey, ascending: false)]
        options.fetchLimit = query.limit
        var predicates: [NSPredicate] = []
        if let sinceMs = query.sinceMs {
            predicates.append(NSPredicate(format: "creationDate >= %@", CommandTime.toDate(sinceMs) as NSDate))
        }
        if let untilMs = query.untilMs {
            predicates.append(NSPredicate(format: "creationDate < %@", CommandTime.toDate(untilMs) as NSDate))
        }
        if !predicates.isEmpty {
            options.predicate = NSCompoundPredicate(andPredicateWithSubpredicates: predicates)
        }
        let result: PHFetchResult<PHAsset>
        if let albumId = query.albumId {
            guard let album = PHAssetCollection.fetchAssetCollections(withLocalIdentifiers: [albumId], options: nil).firstObject else {
                return nil
            }
            result = PHAsset.fetchAssets(in: album, options: options)
        } else {
            result = PHAsset.fetchAssets(with: options)
        }
        var assets: [PhotoAsset] = []
        result.enumerateObjects { asset, _, _ in
            assets.append(Self.toAsset(asset))
        }
        return assets
    }

    func loadImageData(id: String) async -> Data? {
        guard let asset = PHAsset.fetchAssets(withLocalIdentifiers: [id], options: nil).firstObject,
              asset.mediaType == .image else {
            return nil
        }
        let options = PHImageRequestOptions()
        options.isNetworkAccessAllowed = true
        options.deliveryMode = .highQualityFormat
        options.version = .current
        return await FirstAnswer.wait { answer in
            PHImageManager.default().requestImageDataAndOrientation(for: asset, options: options) { data, _, _, _ in
                answer(data)
            }
        }
    }

    private static func toAsset(_ asset: PHAsset) -> PhotoAsset {
        PhotoAsset(
            id: asset.localIdentifier,
            timeMs: asset.creationDate.map(CommandTime.toMs),
            width: asset.pixelWidth,
            height: asset.pixelHeight,
            kind: toKind(asset),
            isFavourite: asset.isFavorite
        )
    }

    private static func toKind(_ asset: PHAsset) -> PhotoKind {
        switch asset.mediaType {
        case .image: asset.mediaSubtypes.contains(.photoLive) ? .live : .photo
        case .video: .video
        default: .other
        }
    }
}
