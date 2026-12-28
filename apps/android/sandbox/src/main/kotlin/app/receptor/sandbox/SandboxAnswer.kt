package app.receptor.sandbox

import android.os.ParcelFileDescriptor

sealed interface SandboxAnswer {
    data object Refused : SandboxAnswer

    data object FileAlreadyExists : SandboxAnswer

    data object Accepted : SandboxAnswer

    data class AcceptedWithJson(val json: String) : SandboxAnswer

    data class AcceptedWithFd(val fd: ParcelFileDescriptor) : SandboxAnswer
}
