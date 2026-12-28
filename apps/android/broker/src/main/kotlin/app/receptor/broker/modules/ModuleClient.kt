package app.receptor.broker.modules

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull
import receptor.core.catchAndRecordFailureRethrowingCancellation
import receptor.core.history.History
import receptor.core.history.HistoryEvent
import receptor.core.cli.CommandFailure
import receptor.core.sandbox.CodeRuntimeCall
import receptor.core.modules.ModuleAbility.Tier
import receptor.core.modules.ModuleCall
import receptor.core.modules.ModuleEvent
import receptor.core.modules.ModuleInterface.Standard
import receptor.core.modules.ModuleProtocol
import receptor.core.modules.places.PlacesCall
import receptor.core.modules.places.PlacesEvent
import receptor.core.modules.places.PlacesRefusal
import receptor.core.modules.places.PlacesRequest
import receptor.core.modules.pin.PinCall
import receptor.core.modules.pin.PinRefusal
import receptor.core.modules.pin.PinReply
import receptor.core.modules.pin.PinRequest
import receptor.core.modules.screen.ScreenCall
import receptor.core.modules.screen.ScreenLimits
import receptor.core.modules.screen.ScreenRefusal
import receptor.core.modules.screen.ScreenReply
import receptor.core.modules.screen.ScreenRequest
import receptor.core.modules.texts.TextsCall
import receptor.core.modules.texts.TextsEvent
import receptor.core.modules.texts.TextsRefusal
import receptor.core.modules.texts.TextsReply
import receptor.core.modules.texts.TextsRequest

internal class ModuleClient(
    private val scope: CoroutineScope,
    private val findEndpoint: (Standard) -> ModuleEndpoint?,
    private val isCurrent: (ModuleEndpoint) -> Boolean,
    private val connector: ModuleConnector,
    private val recordFailure: (String) -> Unit,
    private val history: History = History.None,
) {
    class Answer<A>(val value: A, val png: ByteArray?, val connectionEnded: Deferred<Unit>)

    private val links = mutableMapOf<Standard, Binding>()

    suspend fun <Q : ScreenRequest, A : ScreenReply> call(
        op: ScreenCall<Q, A>,
        args: Q,
        onEvent: ((ScreenReply) -> Unit)? = null,
    ): Answer<A> = call(op, args, SCREEN_FAILURES, {}, onEvent?.let { handler ->
        val event = checkNotNull(op.callback)
        val receive: (String) -> Unit = { handler(event.parse(it)) }
        receive
    })

    suspend fun <Q : TextsRequest, A : TextsReply> call(
        op: TextsCall<Q, A>,
        args: Q,
        onDispatch: () -> Unit = {},
        onEvent: ((TextsEvent.Received) -> Unit)? = null,
    ): Answer<A> = call(op, args, TEXTS_FAILURES, onDispatch, onEvent?.let { handler ->
        val event = checkNotNull(op.callback)
        val receive: (String) -> Unit = { handler(event.parse(it)) }
        receive
    })

    suspend fun watchPlaces(args: PlacesRequest, onEvent: ((PlacesEvent) -> Unit)?): Deferred<Unit> {
        require(args.isWatching == (onEvent != null))
        val receive: ((String) -> Unit)? = onEvent?.let { handler ->
            { json ->
                val event = PlacesCall.callback.parse(json).event
                require(args.accepts(event))
                handler(event)
            }
        }
        return call(PlacesCall, args, PLACES_FAILURES, {}, receive).connectionEnded
    }

    private suspend fun <Q, A> call(
        op: ModuleCall<Q, A>, args: Q, failures: Failures, onDispatch: () -> Unit, onEvent: ((String) -> Unit)?,
    ): Answer<A> {
        val json = recordFailure.catchAndRecordFailureRethrowingCancellation("Invalid module request") {
            op.encodeRequest(args)
        }.getOrNull() ?: throw failures.invalid()
        val sent = transact(op.targetInterface, op.tier, op.code, json, op.timeoutMs(args), failures, op.repliesFd, op.callback, onEvent,
            op.callback?.let { { response -> op.parseReply(response, args) } }, onDispatch = onDispatch)
        val answer = parseAnswer(op, args, sent.packet, failures, sent.binding.ended)
        if (op.callback != null) sent.binding.hasWatch = onEvent != null
        return answer
    }

    suspend fun <Q : ScreenRequest> sendApprovedActivity(
        op: ScreenCall<Q, ScreenReply.Empty>, args: Q, activity: android.app.PendingIntent,
    ) {
        require(op.takesPendingIntent)
        val sent = transact(op.targetInterface, op.tier, op.code, op.encodeRequest(args), op.timeoutMs(args), SCREEN_FAILURES, activity = activity)
        parseAnswer(op, args, sent.packet, SCREEN_FAILURES, sent.binding.ended)
    }

    suspend fun typePin(args: ScreenRequest.PreparePin, provider: ModuleEndpoint, place: String, requireAllowed: suspend () -> Unit) {
        val op = ScreenCall.PREPARE_PIN
        val sent = transact(op.targetInterface, op.tier, op.code, op.encodeRequest(args), op.timeoutMs(args), SCREEN_FAILURES)
        parseAnswer(op, args, sent.packet, SCREEN_FAILURES, sent.binding.ended)
        val sink = sent.packet.proxy ?: throw SCREEN_FAILURES.unavailable()
        requireAllowed()
        if (sent.binding.ended.isCompleted || !isApproved(sent.binding.endpoint)) throw SCREEN_FAILURES.unavailable()
        call(PinCall.TYPE_PIN, PinRequest.Release(place), provider, sink)
    }

    fun findPinProvider(): ModuleEndpoint? = findEndpoint(Standard.SCREEN_PIN)?.takeIf { it.approvedTier >= Tier.ACT }

    suspend fun <Q : PinRequest, A : PinReply> call(op: PinCall<Q, A>, args: Q, provider: ModuleEndpoint, sink: android.os.IBinder? = null): A {
        require((op == PinCall.TYPE_PIN) == (sink != null))
        val json = recordFailure.catchAndRecordFailureRethrowingCancellation("Invalid PIN module request") {
            op.encodeRequest(args)
        }.getOrNull() ?: throw PinRefusal.INVALID.toFailure()
        val packet = transact(op.targetInterface, op.tier, op.code, json, ModuleProtocol.CALL_TIMEOUT_MS, PIN_FAILURES,
            expectedProvider = provider, pinSink = sink).packet
        if (packet.status == ModuleProtocol.REFUSED) {
            val refusal = recordFailure.catchAndRecordFailureRethrowingCancellation("Invalid PIN module refusal") {
                require(packet.png == null)
                PinRefusal.parse(packet.json)
            }.getOrNull() ?: PinRefusal.UNAVAILABLE
            throw refusal.toFailure()
        }
        return recordFailure.catchAndRecordFailureRethrowingCancellation("Invalid PIN module reply") {
            require(packet.status == ModuleProtocol.ACCEPTED && packet.png == null)
            op.parseReply(packet.json)
        }.getOrNull() ?: throw PinRefusal.UNAVAILABLE.toFailure()
    }

    suspend fun callLease(provider: ModuleEndpoint, json: String, receive: EgressReceiver? = null): ModulePacket {
        val call = if (receive == null) CodeRuntimeCall.CLOSE_EGRESS_LEASE else CodeRuntimeCall.OPEN_EGRESS_LEASE
        val packet = transact(
            Standard.CODE, Tier.ACT, call.code, json, ModuleProtocol.CALL_TIMEOUT_MS, LEASE_FAILURES,
            expectedProvider = provider, egress = receive,
        ).packet
        check(packet.status == ModuleProtocol.ACCEPTED)
        return packet
    }

    private suspend fun transact(
        standard: Standard,
        tier: Tier,
        code: Int,
        json: String,
        timeoutMs: Long,
        failures: TransportFailures<*>,
        repliesFd: Boolean = false,
        callback: ModuleEvent<*>? = null,
        onEvent: ((String) -> Unit)? = null,
        parseCallbackReply: ((String) -> Unit)? = null,
        expectedProvider: ModuleEndpoint? = null,
        egress: EgressReceiver? = null,
        activity: android.app.PendingIntent? = null,
        pinSink: android.os.IBinder? = null,
        onDispatch: () -> Unit = {},
    ): Transacted {
        val endpoint = findEndpoint(standard)?.takeIf { it.approvedTier >= tier } ?: throw failures.unavailable()
        if (expectedProvider != null && endpoint != expectedProvider) throw failures.unavailable()
        val binding = getBinding(endpoint)
        val link = binding.ready.await() ?: throw failures.unavailable()
        val receive: ((String) -> Unit)? = onEvent?.let { handler ->
            { event -> if (!binding.ended.isCompleted && !link.ended.isCompleted && findEndpoint(endpoint.standard) == endpoint) handler(event) }
        }
        val transaction = ModuleTransaction(code, json, timeoutMs, repliesFd, callback, receive, parseCallbackReply,
            egress?.let { receive ->
                { call, value ->
                    check(!binding.ended.isCompleted && isApproved(endpoint))
                    receive(call, value)
                }
            },
            pinSink, activity,
        )
        val worker = scope.async {
            if (!isApproved(endpoint) || binding.ended.isCompleted) {
                drop(binding)
                return@async null
            }
            recordFailure.catchAndRecordFailureRethrowingCancellation("Module transaction failed") {
                onDispatch()
                link.transact(transaction)
            }
        }
        val durationMs = history.startTimer()
        var outcome = HistoryEvent.Outcome.UNREACHABLE
        val packet = try {
            withTimeoutOrNull(timeoutMs) {
                select<ModulePacket> {
                    binding.ended.onAwait { throw failures.unavailable() }
                    worker.onAwait { result ->
                        result?.getOrElse { cause ->
                            if (cause is UnsupportedModuleCall && standard == Standard.SCREEN && code == ScreenCall.OPEN_ACTIVITY.code) {
                                throw receptor.core.cli.Reasons.fail(receptor.core.cli.Reason.UNAVAILABLE,
                                    "This version of Receptor Screen can't open apps.",
                                    "Update Receptor Screen, or open Receptor and try again.")
                            }
                            throw failures.unavailable()
                        } ?: throw failures.unavailable()
                    }
                }
            }?.also { outcome = if (it.status == ModuleProtocol.ACCEPTED) HistoryEvent.Outcome.OK else HistoryEvent.Outcome.FAILED } ?: run {
                drop(binding)
                outcome = HistoryEvent.Outcome.TIMED_OUT
                throw failures.timeout()
            }
        } finally {
            history.record { HistoryEvent.ModuleCalled(it, standard.historyModule(), outcome, durationMs()) }
            worker.cancel()
        }
        if (binding.ended.isCompleted || findEndpoint(endpoint.standard) != endpoint) throw failures.unavailable()
        return Transacted(packet, binding)
    }

    fun disconnectPlaces() {
        val binding = synchronized(links) { links[Standard.PLACES] } ?: return
        binding.hasWatch = false
        drop(binding)
    }

    fun onModulesChanged() {
        val obsolete = synchronized(links) { links.values.filter { findEndpoint(it.endpoint.standard) != it.endpoint } }
        obsolete.forEach(::drop)
    }

    fun isConnected(standard: Standard): Boolean = synchronized(links) {
        val binding = links[standard] ?: return@synchronized false
        !binding.ended.isCompleted && binding.link?.ended?.isCompleted == false
    }

    private fun <Q, A> parseAnswer(
        op: ModuleCall<Q, A>, args: Q, packet: ModulePacket, failures: Failures, connectionEnded: Deferred<Unit>,
    ): Answer<A> {
        if (packet.status == ModuleProtocol.REFUSED) {
            val refusal = recordFailure.catchAndRecordFailureRethrowingCancellation("Invalid module refusal") {
                require(packet.png == null)
                failures.parseRefusal(packet.json)
            }.getOrNull() ?: failures.unavailable()
            throw refusal
        }
        return recordFailure.catchAndRecordFailureRethrowingCancellation("Invalid module reply") {
            require(packet.status == ModuleProtocol.ACCEPTED)
            require(op.repliesFd == (packet.png != null))
            val answer = op.parseReply(packet.json, args)
            if (answer is ScreenReply.Screenshot) {
                require(PngFrame.isValid(checkNotNull(packet.png), answer.width, answer.height, ScreenLimits.PNG_MAX_BYTES))
            }
            Answer(answer, packet.png, connectionEnded)
        }.getOrNull() ?: throw failures.unavailable()
    }

    private fun getBinding(endpoint: ModuleEndpoint): Binding = synchronized(links) {
        val previous = links[endpoint.standard]
        if (previous != null && previous.endpoint == endpoint) return@synchronized previous
        if (previous != null) drop(previous)
        val binding = Binding(endpoint)
        links[endpoint.standard] = binding
        binding.job = scope.launch(Dispatchers.IO) { bind(binding) }
        binding
    }

    private suspend fun bind(binding: Binding) {
        val endpoint = binding.endpoint
        var linked: ModuleLink? = null
        try {
            val link = withTimeoutOrNull(ModuleProtocol.BIND_TIMEOUT_MS) {
                recordFailure.catchAndRecordFailureRethrowingCancellation("Module connection failed") {
                    if (isApproved(endpoint)) connector.bind(endpoint).also { linked = it } else null
                }.getOrNull()
            } ?: return
            if (!isApproved(endpoint) || binding.ended.isCompleted) return
            binding.link = link
            binding.ready.complete(link)
            link.ended.await()
        } finally {
            linked?.close()
            drop(binding)
        }
    }

    private fun isApproved(endpoint: ModuleEndpoint): Boolean =
        findEndpoint(endpoint.standard) == endpoint && isCurrent(endpoint)

    private fun drop(binding: Binding) {
        val wasHeld = synchronized(links) { links.remove(binding.endpoint.standard, binding) }
        if (wasHeld && binding.hasWatch) recordFailure("Module watch lost")
        binding.ended.complete(Unit)
        binding.ready.complete(null)
        binding.job?.cancel()
    }

    private open class TransportFailures<E : Exception>(
        val unavailable: () -> E,
        val timeout: () -> E,
    )

    private class Failures(
        val invalid: () -> CommandFailure,
        unavailable: () -> CommandFailure,
        timeout: () -> CommandFailure,
        val parseRefusal: (String) -> CommandFailure,
    ) : TransportFailures<CommandFailure>(unavailable, timeout)

    companion object {
        private val LEASE_FAILURES = TransportFailures({ IllegalStateException() }, { IllegalStateException() })

        private val SCREEN_FAILURES = Failures(
            ScreenRefusal.INVALID::toFailure, ScreenRefusal.UNAVAILABLE::toFailure, ScreenRefusal.TIMEOUT::toFailure,
        ) { ScreenRefusal.parse(it).toFailure() }

        private val PIN_FAILURES = Failures(
            PinRefusal.INVALID::toFailure, PinRefusal.UNAVAILABLE::toFailure, PinRefusal.TIMEOUT::toFailure,
        ) { PinRefusal.parse(it).toFailure() }

        private val PLACES_FAILURES = Failures(
            PlacesRefusal.INVALID::toFailure, PlacesRefusal.UNAVAILABLE::toFailure, PlacesRefusal.TIMEOUT::toFailure,
        ) { PlacesRefusal.parse(it).toFailure() }

        private val TEXTS_FAILURES = Failures(
            TextsRefusal.INVALID::toFailure, TextsRefusal.UNAVAILABLE::toFailure, TextsRefusal.TIMEOUT::toFailure,
        ) { TextsRefusal.parse(it).toFailure() }
    }

    private class Transacted(val packet: ModulePacket, val binding: Binding)

    private class Binding(val endpoint: ModuleEndpoint) {
        val ready = CompletableDeferred<ModuleLink?>()
        val ended = CompletableDeferred<Unit>()
        var job: Job? = null
        @Volatile var hasWatch = false
        @Volatile var link: ModuleLink? = null
    }
}

internal fun Standard.historyModule() = when (this) {
    Standard.SCREEN -> HistoryEvent.Module.SCREEN
    Standard.SCREEN_PIN -> HistoryEvent.Module.PIN
    Standard.TEXTS -> HistoryEvent.Module.TEXTS
    Standard.CODE -> HistoryEvent.Module.CODE
    Standard.PLACES -> HistoryEvent.Module.PLACES
}
