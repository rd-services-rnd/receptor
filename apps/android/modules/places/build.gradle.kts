plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val receptorVersionCode: Int by rootProject.extra
val receptorVersionName: String by rootProject.extra

android {
    namespace = "app.receptor.module.places"
    compileSdk = 37

    defaultConfig {
        applicationId = "app.receptor.module.places"
        minSdk = 34
        targetSdk = 37
        versionCode = receptorVersionCode
        versionName = receptorVersionName
        testInstrumentationRunner = "app.receptor.module.places.PlacesPictureInstrumentation"
    }

    buildFeatures {
        compose = true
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
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.getByName(if (System.getenv("RECEPTOR_KEYSTORE") != null) "release" else "debug")
        }
    }

    sourceSets.getByName("main").kotlin.srcDir("../shared/src/main/kotlin")
    sourceSets.getByName("main").res.srcDir("../shared/src/main/res")
    sourceSets.getByName("androidTest").kotlin.srcDir("../../uikit/src/deviceCheck/kotlin")

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":uikit"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    testImplementation(libs.kotlin.test)
}

tasks.withType<Test>().configureEach {
    val declaration = project.file("src/main/res/raw/module.json")
    val protocol = rootProject.file("../../protocol/modules.json")
    inputs.files(declaration, protocol).withPathSensitivity(PathSensitivity.RELATIVE)
    systemProperty("places.declaration", declaration.path)
    systemProperty("places.protocol", protocol.path)
}
