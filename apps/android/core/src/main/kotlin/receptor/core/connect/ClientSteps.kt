package receptor.core.connect

sealed interface ClientSteps {
    data class Walkthrough(
        val steps: List<String>,
        val finish: String,
        val link: AppLink,
        val finishOnComputer: String = finish,
        val addressStep: Int? = null,
        val whoCanAdd: String? = null,
    ) : ClientSteps {
        val opensOnPhone: Boolean get() = link.parameter != null
    }

    class Command(val intro: String, val toCommand: (String) -> String, val signIn: String) : ClientSteps

    data class Address(val line: String) : ClientSteps
}
