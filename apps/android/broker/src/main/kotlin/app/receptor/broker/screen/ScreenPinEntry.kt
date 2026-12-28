package app.receptor.broker.screen

import app.receptor.broker.BrokerLog
import app.receptor.broker.modules.ModuleClient
import app.receptor.broker.modules.ModuleEndpoint
import receptor.core.apps.SystemPackages
import receptor.core.cli.CommandFailure
import receptor.core.cli.Reason
import receptor.core.modules.pin.PinCall
import receptor.core.modules.pin.PinPlacement
import receptor.core.modules.pin.PinRefusal
import receptor.core.modules.pin.PinReply
import receptor.core.modules.pin.PinRequest
import receptor.core.modules.screen.Node
import receptor.core.modules.screen.ScreenCall
import receptor.core.modules.screen.ScreenPinMask
import receptor.core.modules.screen.ScreenRefusal
import receptor.core.modules.screen.ScreenRequest
import receptor.core.modules.screen.WindowType
import receptor.core.screen.PinTypingHold

internal class ScreenPinEntry(
    private val client: ModuleClient,
    private val hold: PinTypingHold,
    private val mask: ScreenPinMask,
) {
    sealed interface Lookup {
        data object NoField : Lookup
        data object NoPin : Lookup
        class Found(val reply: PinReply.Place, val provider: ModuleEndpoint) : Lookup
    }

    suspend fun find(frame: ScreenFrame): Lookup {
        val facts = frame.toPinFacts()
        val place = PinPlacement.find(facts) ?: return Lookup.NoField
        val request = facts.toPlacementRequest(place)
        val provider = client.findPinProvider() ?: throw PinRefusal.UNAVAILABLE.toFailure()
        val reply = try {
            client.call(PinCall.FIND_PIN_PLACE, request, provider)
        } catch (failure: CommandFailure) {
            if (failure.refusal != Reason.NOT_FOUND) throw failure
            BrokerLog.recordFailure("PIN provider found no saved PIN")
            return Lookup.NoPin
        }
        if (reply.field != place.field.toField() || reply.keys != place.keys.map(Node::id) ||
            frame.packageName == SystemPackages.SYSTEM_UI && reply.ask
        ) {
            BrokerLog.recordFailure("PIN provider returned a mismatched place")
            throw PinRefusal.UNAVAILABLE.toFailure()
        }
        return Lookup.Found(reply, provider)
    }

    suspend fun type(
        pkg: String,
        place: Lookup.Found,
        requireAllowed: suspend () -> Unit,
    ) {
        hold.holdWhileTyping {
            val (frame, placement) = requireCurrentPlace(pkg, place)
            requireAllowed()
            val args = ScreenRequest.PreparePin(pkg, frame.toRef(placement.field), placement.keys.map(frame::toRef))
            mask.save(pkg, place.reply.field)
            client.typePin(args, place.provider, place.reply.place, requireAllowed)
        }
    }

    suspend fun snapshot(pkg: String): ScreenFrame =
        ScreenFrame(pkg, client.call(ScreenCall.SNAPSHOT, ScreenRequest.Snapshot(pkg, keyboard = true)).value)

    private suspend fun requireCurrentPlace(pkg: String, prepared: Lookup.Found): Pair<ScreenFrame, PinPlacement.Place> {
        val frame = snapshot(pkg)
        val actual = PinPlacement.find(frame.toPinFacts()) ?: throw ScreenRefusal.MOVED.toFailure()
        if (actual.field.toField() != prepared.reply.field || actual.keys.isEmpty() != prepared.reply.keys.isEmpty()) {
            throw ScreenRefusal.MOVED.toFailure()
        }
        return frame to actual
    }

    private fun ScreenFrame.toPinFacts() = PinRequest.FindPlace(packageName, nodes, windows)

    private fun PinRequest.FindPlace.toPlacementRequest(place: PinPlacement.Place): PinRequest.FindPlace {
        val relevantWindows = windows.filter { it.packageName == packageName || it.type == WindowType.INPUT_METHOD }
            .map { it.copy(locales = emptyList(), texts = emptyList(), fields = null) }
        val target = place.field.copy(text = null, desc = null)
        val relevantNodes = (listOf(target) + place.keys).map { it.copy(parent = null, labelFor = null, hint = null, role = null) }
        return PinRequest.FindPlace(packageName, relevantNodes, relevantWindows)
    }
}
