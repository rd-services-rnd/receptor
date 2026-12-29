import ReceptorCore

extension OwnerModel {
    @discardableResult
    func finishWelcome(abilities: Set<IosAbility>, healthConsent: HealthConsent? = nil) async -> OwnerProof {
        await turnOnOnce {
            let allowed = await listAllowed(abilities.subtracting([.health]))
            let change = state.planFinishWelcome(abilities: allowed, healthConsent: healthConsent)
            return await applyTurnOn(
                change,
                abilities: change.after.usableDeviceAbilities,
                reason: OwnerReasons.shareAbilities
            )
        }
    }

    @discardableResult
    func stopSharing(_ ability: IosAbility) async -> OwnerProof {
        refusedByIos.remove(ability)
        return await apply(state.planStopSharing(ability), reason: OwnerReasons.share(ability))
    }

    func shareAbility(_ ability: IosAbility, with choices: AgentChoices) async -> OwnerProof {
        await turnOnOnce {
            let verdict = await accessAsker.askIfNeverAsked(ability)
            noteRefusal(ability, verdict: verdict)
            return switch verdict {
            case .refused: .refusedByIos
            case .notAnswered: .notProven(.cancelled)
            case .allowed: await applyTurnOn(
                state.planShare(ability, with: choices.buildShares(ability, agents: agents)),
                abilities: [ability],
                reason: OwnerReasons.share(ability)
            )
            }
        }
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

    private func turnOnOnce(_ turnOn: () async -> OwnerProof) async -> OwnerProof {
        guard !isTurningOnAbilities else {
            return .notProven(.cancelled)
        }
        isTurningOnAbilities = true
        defer { isTurningOnAbilities = false }
        return await turnOn()
    }

    private func listAllowed(_ abilities: Set<IosAbility>) async -> Set<IosAbility> {
        var allowed: Set<IosAbility> = []
        for ability in AbilityGroup.sort(abilities) where await accessAsker.askIfNeverAsked(ability) == .allowed {
            allowed.insert(ability)
        }
        return allowed
    }

    private func applyTurnOn(_ change: OwnerChange, abilities: Set<IosAbility>, reason: String) async -> OwnerProof {
        let proof = await apply(change, reason: reason)
        if proof == .proven {
            onAbilitiesTurnedOn?(abilities)
        }
        return proof
    }
}
