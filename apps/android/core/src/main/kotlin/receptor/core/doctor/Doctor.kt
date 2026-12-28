package receptor.core.doctor

import receptor.core.Exit
import receptor.core.cli.Call
import receptor.core.cli.Command
import receptor.core.cli.Tier

class Doctor(private val readFacts: () -> DoctorFacts) : Command() {
    override val name = "doctor"
    override val summary = "Check what stops Receptor working on this phone, as one report you can share"
    override val tier = Tier.METADATA
    override val details = "Holds no personal data: only the phone's make and model, Android version, and Receptor's own settings."

    override suspend fun run(call: Call): Int {
        val report = DoctorReport(readFacts())
        if (call.json) call.emit(report.toJson()) else call.out(report.toText())
        return Exit.OK
    }
}
