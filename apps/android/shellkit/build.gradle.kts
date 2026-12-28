plugins {
    alias(libs.plugins.android.library)
}

val receptorAbi: String by rootProject.extra

val cliOut = layout.buildDirectory.dir("generated/cli/jniLibs")
val goArch = if (receptorAbi == "x86_64") "amd64" else "arm64"
val buildCli by tasks.registering(Exec::class) {
    val src = rootProject.file("cli")
    inputs.dir(src)
    outputs.dir(cliOut)
    workingDir = src
    environment("GOTOOLCHAIN", "go" + src.resolve(".go-version").readText().trim())
    environment("GOOS", "linux")
    environment("GOARCH", goArch)
    environment("CGO_ENABLED", "0")
    val out = cliOut.get().file("$receptorAbi/libreceptor.so").asFile
    commandLine("go", "build", "-trimpath", "-ldflags=-s -w", "-o", out.absolutePath, ".")
}

android {
    namespace = "app.receptor.shellkit"
    compileSdk = 37

    defaultConfig {
        minSdk = 34
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    sourceSets {
        getByName("main") {
            jniLibs.srcDir(cliOut.get().asFile)
            jniLibs.srcDir(rootProject.file("native/out"))
        }
    }
}

tasks.named("preBuild") { dependsOn(buildCli) }

dependencies {
    api(project(":androidkit"))
    api(project(":shell"))
    api(libs.coroutines.android)
}
