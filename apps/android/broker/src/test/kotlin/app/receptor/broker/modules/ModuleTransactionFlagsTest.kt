package app.receptor.broker.modules

import android.os.IBinder
import receptor.core.modules.ModuleProtocol
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ModuleTransactionFlagsTest {
    @Test fun binderMetadataDoesNotChangeTheDirectionOfACall() {
        for (metadata in listOf(0, 0x12)) {
            assertTrue(ModuleProtocol.isSynchronous(metadata))
            assertFalse(ModuleProtocol.isOneWay(metadata))
            val event = metadata or IBinder.FLAG_ONEWAY
            assertFalse(ModuleProtocol.isSynchronous(event))
            assertTrue(ModuleProtocol.isOneWay(event))
        }
    }
}
