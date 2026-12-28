plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    api(project(":shell"))
    api(libs.ktor.server.core)
    api(libs.ktor.server.cio)
    implementation(libs.ktor.client.cio)
    implementation(libs.ktor.client.websockets)
    testImplementation(libs.kotlin.test)
    testImplementation(testFixtures(project(":core")))
    testImplementation(libs.ktor.server.test.host)
    testImplementation(libs.ktor.server.websockets)
    testImplementation(libs.coroutines.test)
}

tasks.register("writeRelayPhoneClasspath") {
    val classpath: FileCollection = sourceSets.test.get().runtimeClasspath
    val output = layout.buildDirectory.file("relay-phone-classpath.txt")
    inputs.files(classpath)
    outputs.file(output)
    doLast { output.get().asFile.writeText(classpath.asPath) }
}
