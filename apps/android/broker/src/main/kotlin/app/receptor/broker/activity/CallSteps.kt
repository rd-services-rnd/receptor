package app.receptor.broker.activity

import java.util.concurrent.ConcurrentHashMap

class CallSteps {
    data class Step(val ok: Boolean, val command: String, val reason: String?)
    class Call(val steps: MutableList<Step> = mutableListOf(), var asked: Int = 0, val at: Long = System.currentTimeMillis())

    private val calls = ConcurrentHashMap<String, Call>()

    private fun of(id: String): Call {
        if (calls.size > 200) calls.entries.sortedBy { it.value.at }.take(100).forEach { calls.remove(it.key) }
        return calls.getOrPut(id) { Call() }
    }

    fun step(id: String, ok: Boolean, command: String, reason: String?) {
        if (id.isEmpty()) return
        synchronized(this) { of(id).steps += Step(ok, command, reason) }
    }

    fun asked(id: String) { if (id.isNotEmpty()) synchronized(this) { of(id).asked++ } }

    fun take(id: String): Call? = calls.remove(id)
}
