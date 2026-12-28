package app.receptor.broker.ui

import kotlin.test.Test
import kotlin.test.assertEquals

class ArmedLogTest {
    @Test fun `the answers of one request log once however many buttons arm`() {
        var lines = 0
        val log = ArmedLog { lines++ }
        repeat(4) { log.recordOncePerKey("request-1") }
        assertEquals(1, lines)
    }

    @Test fun `the next request logs again`() {
        var lines = 0
        val log = ArmedLog { lines++ }
        log.recordOncePerKey("request-1")
        log.recordOncePerKey("request-1")
        log.recordOncePerKey("request-2")
        log.recordOncePerKey("request-2")
        assertEquals(2, lines)
    }

    @Test fun `buttons armed without a key log once`() {
        var lines = 0
        val log = ArmedLog { lines++ }
        log.recordOncePerKey(null)
        log.recordOncePerKey(null)
        assertEquals(1, lines)
    }
}
