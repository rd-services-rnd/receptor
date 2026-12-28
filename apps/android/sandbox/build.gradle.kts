import groovy.json.JsonSlurper
import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.TaskAction
import org.gradle.process.CommandLineArgumentProvider
import java.io.File

plugins {
    alias(libs.plugins.android.application)
}

val receptorVersionCode: Int by rootProject.extra
val receptorVersionName: String by rootProject.extra
val receptorAbi: String by rootProject.extra
val receptorProtocolFolder: File by rootProject.extra

class SandboxFlavour(val key: String, val packageName: String, val hasInternet: Boolean) {
    val network = if (hasInternet) "online" else "offline"
    val number = key.removePrefix(network).toInt()
}

abstract class GenerateModuleDeclarationTask : DefaultTask() {
    @get:Input
    abstract val slotKey: Property<String>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun generate() {
        val file = outputDir.file("raw/module.json").get().asFile
        file.parentFile.mkdirs()
        file.writeText(
            """{"version":1,"id":"app.receptor.module.code","interfaces":["code/1"],"slot":"${slotKey.get()}","abilities":[]}""" + "\n",
        )
    }
}

val sandboxFlavours: List<SandboxFlavour> = run {
    val protocol = JsonSlurper().parse(receptorProtocolFolder.resolve("sandboxes.json")) as Map<*, *>
    (protocol["slots"] as Map<*, *>).map { (key, slot) ->
        slot as Map<*, *>
        SandboxFlavour(key as String, slot["package"] as String, slot["internet"] as Boolean)
    }
}

android {
    namespace = "app.receptor.sandbox"
    compileSdk = 37

    defaultConfig {
        minSdk = 34
        targetSdk = 37
        versionCode = receptorVersionCode
        versionName = receptorVersionName
        ndk { abiFilters += receptorAbi }
        buildConfigField("String", "FLAVOUR_TABLE", "\"" + sandboxFlavours.joinToString(",") { "${it.key}=${it.packageName}:${it.hasInternet}" } + "\"")
    }

    flavorDimensions += "slot"
    productFlavors {
        sandboxFlavours.forEach { flavour ->
            create(flavour.key) {
                dimension = "slot"
                applicationId = flavour.packageName
                resValue("string", "sandbox_label", "Receptor Sandbox (${flavour.network} ${flavour.number})")
            }
        }
    }

    sourceSets {
        getByName("main").kotlin.srcDir("../modules/shared/src/main/kotlin")
        getByName("main").res.srcDir("../modules/shared/src/main/res")
        sandboxFlavours.forEach { flavour ->
            getByName(flavour.key) {
                if (!flavour.hasInternet) manifest.srcFile("src/offline/AndroidManifest.xml")
                res.srcDir("src/${flavour.network}/res")
                res.srcDir("src/slot${flavour.number}/res")
            }
        }
    }

    signingConfigs {
        create("release") {
            System.getenv("RECEPTOR_KEYSTORE")?.let { path ->
                storeFile = file(path)
                storePassword = System.getenv("RECEPTOR_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("RECEPTOR_KEY_ALIAS") ?: "receptor"
                keyPassword = System.getenv("RECEPTOR_KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName(if (System.getenv("RECEPTOR_KEYSTORE") != null) "release" else "debug")
        }
    }

    buildFeatures {
        buildConfig = true
        resValues = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
            keepDebugSymbols += "**/*.so"
        }
        resources.excludes += setOf("META-INF/INDEX.LIST", "META-INF/*.kotlin_module")
    }
}

dependencies {
    implementation(project(":shellkit"))
    testImplementation(libs.kotlin.test)
}

androidComponents.onVariants { variant ->
    val slotKey = variant.productFlavors.single { it.first == "slot" }.second
    val variantName = variant.name.replaceFirstChar(Char::uppercase)
    val generateDeclaration = tasks.register<GenerateModuleDeclarationTask>("generate${variantName}ModuleDeclaration") {
        this.slotKey.set(slotKey)
    }
    variant.sources.res?.addGeneratedSourceDirectory(generateDeclaration, GenerateModuleDeclarationTask::outputDir)
    val declarationFile = generateDeclaration.flatMap { it.outputDir.file("raw/module.json") }
    val protocol = rootProject.file("../../protocol/modules.json")
    tasks.matching { it.name == "test${variantName}UnitTest" }.configureEach {
        dependsOn(generateDeclaration)
        val testTask = this as Test
        testTask.inputs.file(declarationFile).withPathSensitivity(PathSensitivity.RELATIVE)
        testTask.inputs.file(protocol).withPathSensitivity(PathSensitivity.RELATIVE)
        testTask.jvmArgumentProviders.add(CommandLineArgumentProvider {
            listOf(
                "-Dsandbox.declaration=${declarationFile.get().asFile.path}",
                "-Dsandbox.protocol=${protocol.path}",
            )
        })
    }
}
