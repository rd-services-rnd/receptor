package receptor.core.connect

sealed interface ClientSteps {
    data class Walkthrough(
        val beforeAddress: List<String>,
        val afterAddress: List<String>,
        val finish: String,
        val link: AppLink,
    ) : ClientSteps

    class Command(val intro: String, val toCommand: (String) -> String, val signIn: String) : ClientSteps

    data class Address(val line: String) : ClientSteps
}
