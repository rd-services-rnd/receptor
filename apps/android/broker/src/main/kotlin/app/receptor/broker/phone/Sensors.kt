package app.receptor.broker.phone

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import app.receptor.broker.BrokerApp
import app.receptor.broker.risk.requirePermission
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.Exit
import receptor.core.abilities.AskablePermissions
import receptor.core.cli.Call
import receptor.core.cli.Command
import receptor.core.cli.CommandFailure
import receptor.core.cli.Opt
import receptor.core.cli.Tier
import receptor.core.cli.ArgumentParser
import receptor.core.cli.SensorInput
import java.time.Instant

private const val FIRST_READING_TIMEOUT_MS = 10_000L

private fun shortType(s: Sensor) = s.stringType.removePrefix("android.sensor.")

class SensorList(private val app: BrokerApp) : Command() {
    override val name = "sensor list"
    override val summary = "Sensors on this phone"
    override val tier = Tier.METADATA
    override val listing = true

    override suspend fun run(call: Call): Int {
        val sm = app.getSystemService(SensorManager::class.java)
        call.emitList(sm.getSensorList(Sensor.TYPE_ALL).map { s ->
            buildJsonObject {
                put("type", shortType(s))
                put("name", s.name)
                put("vendor", s.vendor)
                put("wake_up", s.isWakeUpSensor)
                put("max_rate_hz", if (s.minDelay > 0) 1_000_000 / s.minDelay else 0)
            }
        })
        return Exit.OK
    }
}

class SensorRead(private val app: BrokerApp) : Command() {
    override val arguments = ArgumentParser(SensorInput::parse)
    override val name = "sensor read"
    override val usage = "<type>"
    override val summary = "Read a sensor once, or record it for a while (big recordings go to a file)"
    override val tier = Tier.READ
    override val options = listOf(
        Opt("duration", "DURATION", "record for this long, e.g. 10s (default: one reading)"),
        Opt("rate", "normal|ui|game|fastest", "how often to sample (default normal, about 5 Hz)"),
        Opt("out", "PATH", "write samples to this file"),
    )
    override val details = "Types come from 'receptor sensor list', e.g. accelerometer, light, pressure, step_counter."

    override suspend fun run(call: Call): Int {
        val input = call.arguments(arguments)
        val wanted = input.wanted.getOrThrow()
        val sm = app.getSystemService(SensorManager::class.java)
        val sensor = sm.getSensorList(Sensor.TYPE_ALL).firstOrNull { shortType(it) == wanted || it.stringType == wanted || it.name == wanted }
            ?: throw CommandFailure(Exit.USAGE, "no sensor '$wanted'; see 'receptor sensor list'")
        if (sensor.type == Sensor.TYPE_STEP_COUNTER || sensor.type == Sensor.TYPE_STEP_DETECTOR) {
            requirePermission(app, android.Manifest.permission.ACTIVITY_RECOGNITION, "physical activity")
        }
        if (sensor.type == Sensor.TYPE_HEART_RATE) requirePermission(app, AskablePermissions.getHeartRateSensorPermission(Build.VERSION.SDK_INT), "body sensors")
        val rate = when (input.rate.getOrThrow()) {
            SensorInput.Rate.NORMAL -> SensorManager.SENSOR_DELAY_NORMAL
            SensorInput.Rate.UI -> SensorManager.SENSOR_DELAY_UI
            SensorInput.Rate.GAME -> SensorManager.SENSOR_DELAY_GAME
            SensorInput.Rate.FASTEST -> SensorManager.SENSOR_DELAY_FASTEST
        }
        val recording = input.recording.getOrThrow()
        val samples = mutableListOf<JsonObject>()
        val first = CompletableDeferred<Unit>()
        val bootOffsetMs = System.currentTimeMillis() - android.os.SystemClock.elapsedRealtime()
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                synchronized(samples) {
                    if (samples.size < MAX_SAMPLES) samples += buildJsonObject {
                        put("time", Instant.ofEpochMilli(bootOffsetMs + e.timestamp / 1_000_000).toString())
                        put("values", JsonArray(e.values.map { JsonPrimitive(it) }))
                        put("accuracy", e.accuracy)
                    }
                }
                first.complete(Unit)
            }
            override fun onAccuracyChanged(s: Sensor?, accuracy: Int) = Unit
        }
        sm.registerListener(listener, sensor, rate)
        try {
            when (recording) {
                SensorInput.Recording.Once -> withTimeoutOrNull(FIRST_READING_TIMEOUT_MS) { first.await() }
                    ?: throw CommandFailure(Exit.TIMEOUT, "no reading within 10 s (some sensors only report changes)")
                is SensorInput.Recording.ForDuration -> kotlinx.coroutines.delay(recording.durationMs)
            }
        } finally {
            sm.unregisterListener(listener)
        }
        val taken = synchronized(samples) { samples.toList() }
        when (recording) {
            SensorInput.Recording.Once -> call.emit(taken.first())
            is SensorInput.Recording.ForDuration -> call.emitList(taken)
        }
        return Exit.OK
    }

    companion object {
        const val MAX_SAMPLES = 200_000
    }
}
