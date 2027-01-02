package app.receptor.broker

import app.receptor.broker.modules.DiscoveredPackage
import app.receptor.broker.modules.DiscoveredService
import app.receptor.broker.modules.ModuleClient
import app.receptor.broker.modules.ModuleEndpoint
import app.receptor.broker.modules.ModuleLink
import app.receptor.broker.modules.ModulePacket
import app.receptor.broker.modules.ModuleTransaction
import app.receptor.broker.risk.ScreenShotGuard
import app.receptor.broker.screen.ScreenShot
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import receptor.core.Clock
import receptor.core.Exit
import receptor.core.apps.SystemPackages
import receptor.core.cli.Caller
import receptor.core.cli.CommandRegistry
import receptor.core.cli.Io
import receptor.core.cli.Reason
import receptor.core.cli.Reasons
import receptor.core.cli.StdinLimit
import receptor.core.files.PathKindResult
import receptor.core.modules.ModuleAbility
import receptor.core.modules.ModuleInterface.Standard
import receptor.core.modules.ModuleProtocol
import receptor.core.modules.screen.Bounds
import receptor.core.modules.screen.Field
import receptor.core.modules.screen.ScreenCall
import receptor.core.modules.screen.ScreenPinMask
import receptor.core.modules.screen.ScreenReply
import receptor.core.modules.screen.Window
import receptor.core.modules.screen.WindowType
import receptor.core.policy.RecentCodes
import receptor.core.screen.HiddenNotificationText
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.util.concurrent.CopyOnWriteArrayList
import javax.imageio.ImageIO
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ScreenCommandRoutingTest {
    @Test fun screenShotWritesThePngFromTheApprovedModule() = runBlocking {
        Fixture().use {
            assertEquals(Exit.OK, it.shot())
            assertContentEquals(it.png, it.io.writes.getValue("shot.png"))
            assertEquals(listOf(Standard.SCREEN), it.calledProviders.toList())
        }
    }

    @Test fun screenShotWritesAFullSizePictureThatBarelyCompresses() = runBlocking {
        Fixture(buildNoise(1344, 2992)).use {
            assertEquals(Exit.OK, it.shot())
            assertContentEquals(it.png, it.io.writes.getValue("shot.png"))
        }
    }

    @Test fun screenShotRefusesAHiddenWindowAndNeverWritesThePng() = runBlocking {
        Fixture().use {
            it.windows += Window(2, WindowType.APPLICATION, HIDDEN_PACKAGE, false, emptyList(), emptyList())
            assertEquals(Exit.DENIED, it.shot())
            assertTrue(it.io.errors.contains("hidden"))
            assertTrue(it.io.writes.isEmpty())
        }
    }

    @Test fun screenShotRefusesASingleUseCodeOrHiddenNotificationInAnotherWindow() = runBlocking {
        Fixture().use {
            val shade = Window(2, WindowType.SYSTEM, SystemPackages.SYSTEM_UI, false, emptyList(), emptyList())
            it.windows += shade.copy(texts = listOf("Your verification code is 867530"))
            assertEquals(Exit.DENIED, it.shot())
            assertTrue(it.io.errors.contains("one-time code"))
            assertTrue(it.io.writes.isEmpty())
            it.windows = it.windows.dropLast(1) + shade.copy(texts = listOf("Private notification"))
            assertEquals(Exit.DENIED, it.shot())
            assertTrue(it.io.errors.contains("notification"))
            assertTrue(it.io.writes.isEmpty())
        }
    }

    @Test fun screenShotRefusesTheMaskedFieldAfterTheAppLeavesTheFront() = runBlocking {
        Fixture().use {
            it.pinMask.save(APP_PACKAGE, it.pinField)
            it.pinMask.handleFront("example.other")
            val otherBounds = Bounds(20, 20, 80, 80)
            val fromScreenProvider = it.pinField.copy(bounds = otherBounds)
            it.windows = it.windows.map { window -> window.copy(fields = listOf(fromScreenProvider)) }
            assertTrue(it.pinMask.isMasked(APP_PACKAGE, fromScreenProvider))
            assertEquals(Exit.DENIED, it.shot())
            assertTrue(it.io.errors.contains("saved PIN"))
            assertTrue(it.io.writes.isEmpty())
            assertEquals(listOf(Standard.SCREEN), it.calledProviders.toList())
        }
    }

    private fun buildNoise(width: Int, height: Int) = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB).apply {
        val random = Random(1)
        setRGB(0, 0, width, height, IntArray(width * height) { random.nextInt() }, 0, width)
    }

    private class Fixture(private val picture: BufferedImage = BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB)) : AutoCloseable {
        private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        private val screenProvider = endpoint(Standard.SCREEN, "example.screen")
        val pinMask = ScreenPinMask("example.broker")
        val pinField = Field("example.app:id/pin", "android.widget.EditText", Bounds(10, 10, 50, 50))
        val png = ByteArrayOutputStream().also {
            check(ImageIO.write(picture, "PNG", it))
        }.toByteArray()
        val io = RecordingIo()
        val calledProviders = CopyOnWriteArrayList<Standard>()
        @Volatile var windows = listOf(Window(1, WindowType.APPLICATION, APP_PACKAGE, true, listOf("en-GB"), emptyList(), emptyList()))
        val client = ModuleClient(scope, { screenProvider.takeIf { provider -> provider.standard == it } }, { true }, { provider ->
            object : ModuleLink {
                override val ended = CompletableDeferred<Unit>()
                override suspend fun transact(request: ModuleTransaction): ModulePacket {
                    calledProviders += provider.standard
                    return when (request.code) {
                        ScreenCall.SCREENSHOT.code -> {
                            assertEquals(Standard.SCREEN, provider.standard)
                            val reply = ScreenReply.Screenshot(picture.width, picture.height, windows)
                            ModulePacket(ModuleProtocol.ACCEPTED, ScreenCall.SCREENSHOT.encodeReply(reply), png)
                        }
                        else -> error("Unexpected transaction")
                    }
                }

                override fun close() { ended.complete(Unit) }
            }
        }, {})

        private val commands = CommandRegistry({}, { null }).apply {
            add(ScreenShot({
                ScreenShotGuard.capture(client, APP_PACKAGE) { facts ->
                    ScreenShotGuard.requireNothingHiddenShown(
                        facts, { if (it == HIDDEN_PACKAGE) throw Reasons.fail(Reason.HIDDEN, "The app on screen is hidden from agents.") },
                        pinMask, null, HiddenNotificationText.Known(listOf("Private notification")), RecentCodes(io.clock), emptySet(),
                    )
                }
            }, { null }))
        }

        suspend fun shot(): Int = commands.dispatch(listOf("screen", "shot", "--json", "--out", "shot.png"), Caller("agent", "Agent", ""), io)

        override fun close() { scope.cancel() }
    }

    internal class RecordingIo : Io {
        override val clock = Clock { 0L }
        override val cwd = "/work"
        override val home = "/work"
        val writes = mutableMapOf<String, ByteArray>()
        val errors = StringBuilder()
        override suspend fun err(text: String) { errors.append(text) }
        override suspend fun out(text: String) = Unit
        override suspend fun stdin(): ByteArray = error("No input")
        override suspend fun copyStdin(to: OutputStream, limit: StdinLimit): Long = error("No input")
        override suspend fun readPathKind(path: String): PathKindResult = error("No file lookup")
        override suspend fun writePhoto(path: String, data: ByteArray, commit: (() -> Unit) -> Unit): String {
            commit { writes[path] = data }
            return path
        }
        override suspend fun writeFile(path: String, data: ByteArray): String {
            writes[path] = data
            return path
        }
    }

    companion object {
        private const val APP_PACKAGE = "example.app"
        private const val HIDDEN_PACKAGE = "example.hidden"

        private fun endpoint(standard: Standard, pkg: String): ModuleEndpoint {
            val pins = setOf("0".repeat(64))
            return ModuleEndpoint(standard, DiscoveredService(pkg, true, ModuleProtocol.BIND_PERMISSION, 1, "$pkg.Service"),
                DiscoveredPackage(pkg, "Screen", pins, emptyList(), false, 1, 1), pins, ModuleAbility.Tier.ACT)
        }
    }
}
