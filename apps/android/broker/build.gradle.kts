import java.time.LocalDate

val githubRepository = providers.gradleProperty("receptor.repository").get()
    .also { require(Regex("[A-Za-z0-9-]+/[A-Za-z0-9._-]+").matches(it)) { "receptor.repository must be owner/name" } }

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.kotlin.compose)
}

val receptorVersionCode: Int by rootProject.extra
val receptorVersionName: String by rootProject.extra

android {
    namespace = "app.receptor.broker"
    compileSdk = 37

    defaultConfig {
        applicationId = "app.receptor.broker"
        minSdk = 34
        targetSdk = 37
        testInstrumentationRunner = "app.receptor.broker.CommandBoundaryInstrumentation"
        versionCode = receptorVersionCode
        versionName = receptorVersionName
        manifestPlaceholders["receptorCommit"] = System.getenv("GITHUB_SHA") ?: "local"
        manifestPlaceholders["receptorBranch"] = (System.getenv("GITHUB_HEAD_REF")?.takeIf { it.isNotEmpty() } ?: System.getenv("GITHUB_REF_NAME")) ?: "local"
        manifestPlaceholders["receptorBuilt"] = LocalDate.now().toString()
        buildConfigField("String", "PROJECT_URL", "\"https://github.com/$githubRepository\"")
        buildConfigField("String", "RELAY_NARROW_KEY", "\"${readRelayNarrowKey()}\"")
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

    sourceSets.getByName("androidTest").kotlin.srcDir("../uikit/src/deviceCheck/kotlin")

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    sourceSets {
        getByName("androidTest").assets.directories.add("src/test/resources/schema-fixtures")
    }

    packaging {
        resources.excludes += setOf("META-INF/INDEX.LIST", "META-INF/*.kotlin_module", "META-INF/io.netty.versions.properties")
    }
}

dependencies {
    implementation(libs.mlkit.text.recognition)
    implementation(libs.mlkit.image.labeling)
    implementation(libs.camera.view)
    implementation(libs.camera.lifecycle)
    implementation(libs.camera.camera2)
    implementation(libs.camera.core)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime.compose)
    debugImplementation(libs.compose.ui.tooling)
    implementation(project(":server"))
    implementation(project(":androidkit"))
    implementation(project(":uikit"))
    implementation(libs.coroutines.android)
    implementation(libs.health.connect)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.coroutines.test)
    testImplementation(testFixtures(project(":core")))
    androidTestImplementation(testFixtures(project(":core")))
}

fun readRelayNarrowKey(): String {
    val key = providers.gradleProperty("receptor.relayNarrowKey").get()
    require(Regex("^([A-Za-z0-9+/]{121}[AQgw]==)?$").matches(key)) { "receptor.relayNarrowKey must be empty or one P-256 public key, SPKI DER in base64" }
    return key
}
