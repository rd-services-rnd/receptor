package receptor.core.doctor

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class DoctorReport(private val facts: DoctorFacts) {
    private val findings: List<Finding> = DoctorRules.listFindings(facts)

    fun toJson(): JsonObject = buildJsonObject {
        val device = facts.device
        put("vendor", device.vendor.key)
        put("manufacturer", device.manufacturer)
        put("model", device.model)
        put("android", device.androidRelease)
        put("sdk", device.sdkInt)
        put("security_patch", device.securityPatch)
        put("battery_limit", device.vendor.batteryLimit)
        put("findings", buildJsonArray {
            findings.forEach { f ->
                add(buildJsonObject {
                    put("check", f.check.key)
                    put("status", f.status.key)
                    put("detail", f.detail)
                    f.advice?.let { put("advice", it) }
                    f.settings?.let { put(it.kind.jsonKey, it.target) }
                })
            }
        })
        FindingStatus.entries.forEach { s -> put(s.key, findings.count { it.status == s }) }
    }

    fun toText(): String = buildString {
        val device = facts.device
        append("Receptor doctor\n")
        append("Phone: ${device.manufacturer} ${device.model}, ${device.vendor.label}\n")
        append("Battery limit on this phone: ${device.vendor.batteryLimit}\n\n")
        findings.forEach { f ->
            append("[${f.status.key}] ${f.detail}\n")
            f.advice?.let { append("  Fix: $it\n") }
            f.settings?.let { append("  ${it.kind.label}: ${it.target}\n") }
        }
        append('\n')
        append(FindingStatus.entries.joinToString(", ") { s -> "${findings.count { it.status == s }} ${s.key}" })
        append('\n')
    }
}
