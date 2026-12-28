package app.receptor.module.screen

import android.os.IBinder
import java.lang.reflect.Proxy
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ScreenRegistrationsTest {
    @Test fun failedSetupUnlinksBothCallbacksExactlyOnce() = runBlocking {
        val calls = mutableListOf<String>()
        val binder = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(IBinder::class.java)) { _, method, _ ->
            calls += method.name
            method.name == "unlinkToDeath"
        } as IBinder
        val registrations = ScreenRegistrations(this, ActingIndicator(), ScreenSnapshots())
        assertFailsWith<IllegalStateException> { registrations.watch(binder) { error("Front unavailable") } }
        assertEquals(listOf("linkToDeath", "unlinkToDeath"), calls)
        calls.clear()
        assertFailsWith<IllegalStateException> { registrations.showActing(binder) { error("Overlay unavailable") } }
        assertEquals(listOf("linkToDeath", "unlinkToDeath"), calls)
        registrations.close()
        assertEquals(2, calls.size)
    }
}
