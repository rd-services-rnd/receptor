plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.kotlin.compose) apply false
}

extra["receptorVersionCode"] = (System.getenv("RECEPTOR_BUILD") ?: System.getenv("GITHUB_RUN_NUMBER"))?.toIntOrNull() ?: 1
extra["receptorVersionName"] = System.getenv("RECEPTOR_VERSION") ?: "0.3.0-dev"
extra["receptorAbi"] = (findProperty("receptor.abi") as String?) ?: "arm64-v8a"

val protocolFolder = rootDir.resolve("../../protocol").canonicalFile
extra["receptorProtocolFolder"] = protocolFolder

val pretendPhoneAnswers = rootDir.resolve("../../services/relay/test/prompts/recorded/android.json").canonicalFile

subprojects {
    tasks.withType<Test>().configureEach {
        systemProperty("receptor.protocol", protocolFolder.path)
        inputs.dir(protocolFolder).withPathSensitivity(PathSensitivity.RELATIVE)
        if (project.name == "broker") {
            systemProperty("receptor.pretendPhoneAnswers", pretendPhoneAnswers.path)
            inputs.files(pretendPhoneAnswers).withPathSensitivity(PathSensitivity.NONE)
        }
    }
}
