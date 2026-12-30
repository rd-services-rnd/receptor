extension OpenAccessRound {
    static func build(
        folder: StorageFolder,
        model: OwnerModel,
        sharedFiles: SharedFilesModel,
        permissionRequests: PermissionRequestsModel,
        address: AddressModel
    ) -> OpenAccessRound {
        OpenAccessRound(
            model: model,
            store: VersionedFileStore(folder: folder, name: .accessAsks, unreadableName: .accessAsksUnreadable),
            isScreenBusy: { [weak sharedFiles, weak permissionRequests, weak address] in
                sharedFiles?.shownRequestId != nil || permissionRequests?.shownRequestId != nil
                    || address?.isSigningIn == true || CoveredScreen.isCovered()
            }
        )
    }
}
