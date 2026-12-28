extension OwnerState {
    public func findLinkRefusal(connectionId: String) -> IosGateRefusal? {
        guard !pause.isPaused else {
            return .pausedEverywhere
        }
        guard let agent = findAgent(connectionId), !agent.pause.isPaused else {
            return .agentPaused
        }
        return nil
    }

    public func isDownloadHeld(_ link: FileLink) -> Bool {
        isPaused(connectionId: link.connectionId)
    }

    public func canServeDownload(_ link: FileLink) -> Bool {
        canServe(FilesShareSource.find(link.path).ability, connectionId: link.connectionId)
    }

    public func canReceiveUpload(_ link: UploadLink) -> Bool {
        canServe(.files, connectionId: link.connectionId)
    }

    private func canServe(_ ability: IosAbility, connectionId: String) -> Bool {
        !isPaused(connectionId: connectionId)
            && usableDeviceAbilities.contains(ability)
            && findAgent(connectionId)?.abilities.contains(ability) == true
    }
}
