package receptor.core

import kotlin.coroutines.cancellation.CancellationException

typealias FailureRecorder = (String) -> Unit

inline fun <T> FailureRecorder.catchAndRecordFailure(
    message: String,
    recordExpectedFailure: FailureRecorder = { this(it) },
    isExpectedFailure: (Throwable) -> Boolean = { false },
    block: () -> T,
): Result<T> = runCatching(block).onFailure {
    recordCaughtFailure(it, message, recordExpectedFailure, isExpectedFailure)
}

inline fun <T> FailureRecorder.catchAndRecordFailureRethrowingCancellation(
    message: String,
    recordExpectedFailure: FailureRecorder = { this(it) },
    isExpectedFailure: (Throwable) -> Boolean = { false },
    block: () -> T,
): Result<T> = runCatching(block).onFailure {
    if (it is CancellationException) throw it
    recordCaughtFailure(it, message, recordExpectedFailure, isExpectedFailure)
}

@PublishedApi
internal inline fun FailureRecorder.recordCaughtFailure(
    failure: Throwable,
    message: String,
    recordExpectedFailure: FailureRecorder,
    isExpectedFailure: (Throwable) -> Boolean,
) {
    if (isExpectedFailure(failure)) recordExpectedFailure(message) else this(message)
}

inline fun FailureRecorder.runOrLetRecorderHandleFailure(message: String, block: () -> Unit) {
    catchAndRecordFailure(message, block = block)
}
