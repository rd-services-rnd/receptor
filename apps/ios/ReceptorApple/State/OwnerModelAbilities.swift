import ReceptorCore

extension OwnerModel {
    @discardableResult
    func stopSharing(_ ability: IosAbility) async -> OwnerProof {
        refusedByIos.remove(ability)
        return await apply(state.planStopSharing(ability), reason: OwnerReasons.share(ability))
    }

    func shareAbility(_ ability: IosAbility, with choices: AgentChoices) async -> OwnerProof {
        await turnOn(ability) {
            await apply(
                state.planShare(ability, with: choices.buildShares(ability, agents: agents)),
                reason: OwnerReasons.share(ability)
            )
        }
    }

    func turnOn(_ ability: IosAbility, approve: () async -> OwnerProof) async -> OwnerProof {
        guard !isTurningOnAbilities else {
            return .notProven(.cancelled)
        }
        isTurningOnAbilities = true
        defer { isTurningOnAbilities = false }
        let verdict = await accessAsker.askIfNeverAsked(ability)
        noteRefusal(ability, verdict: verdict)
        switch verdict {
        case .refused: return .refusedByIos
        case .notAnswered: return .notProven(.cancelled)
        case .allowed: break
        }
        let proof = await approve()
        if proof == .proven {
            onAbilitiesTurnedOn?([ability])
        }
        return proof
    }

    func agreeToHealth(with choices: AgentChoices) async -> OwnerProof {
        let shares = choices.buildShares(.health, agents: agents)
        let proof = await apply(
            state.planHealthConsent(atMs: clock.nowMs(), shares: shares),
            reason: OwnerReasons.share(.health)
        )
        if proof == .proven {
            _ = await healthPermission.askAccess()
        }
        return proof
    }

    func isOnDevice(_ ability: IosAbility) -> Bool {
        ability != .health || healthPermission.isAvailable()
    }

    func canStartSharing(_ ability: IosAbility) async -> Bool {
        await checkRefusal(ability)
        return !refusedByIos.contains(ability)
    }

    func recheckRefusals() async {
        for ability in refusedByIos {
            await checkRefusal(ability)
        }
    }

    private func checkRefusal(_ ability: IosAbility) async {
        noteRefusal(ability, verdict: IosAccessVerdict.decide(await accessAsker.findAccess(ability)))
    }

    private func noteRefusal(_ ability: IosAbility, verdict: IosAccessVerdict) {
        if verdict == .refused {
            refusedByIos.insert(ability)
        } else {
            refusedByIos.remove(ability)
        }
    }
}
