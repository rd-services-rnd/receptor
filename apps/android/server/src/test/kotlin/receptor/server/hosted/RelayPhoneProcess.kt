package receptor.server.hosted

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import java.nio.file.Files
import kotlin.system.exitProcess

fun main() {
    val events = System.out
    System.setOut(System.err)
    val recordFailure: (String) -> Unit = { System.err.println(it) }
    val settings = RelayPhoneSettings.parse(System.getenv())
    val folder = Files.createTempDirectory("receptor-relay-phone").toFile()
    LoopbackRelay.resolveOnly(setOf(settings.controlUri.host, settings.gatewayHost), folder.resolve("hosts"))
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val report: (RelayPhoneEvent) -> Unit = { event ->
        synchronized(events) {
            events.println(event.toLine())
            events.flush()
        }
    }
    try {
        LoopbackRelay.createClient().use { client ->
            val phone = RelayPhone(settings, folder.resolve("home").apply { mkdirs() }, client, scope, report, recordFailure)
            phone.run(RelayPhoneCommand.ONLINE)
            generateSequence(::readLine)
                .mapNotNull { RelayPhoneCommand.find(it, recordFailure) }
                .takeWhile { it != RelayPhoneCommand.QUIT }
                .forEach(phone::run)
            phone.run(RelayPhoneCommand.QUIT)
        }
    } finally {
        scope.cancel()
        folder.deleteRecursively()
    }
    exitProcess(0)
}
