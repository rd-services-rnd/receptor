import java.time.LocalDate

plugins {
    alias(libs.plugins.android.application)
}

val receptorVersionCode: Int by rootProject.extra
val receptorVersionName: String by rootProject.extra

android {
    namespace = "app.receptor.runtime"
    compileSdk = 37

    defaultConfig {
        applicationId = "app.receptor.runtime"
        minSdk = 34
        targetSdk = 37
        versionCode = receptorVersionCode
        versionName = receptorVersionName
        manifestPlaceholders["receptorCommit"] = System.getenv("GITHUB_SHA") ?: "local"
        manifestPlaceholders["receptorBranch"] = (System.getenv("GITHUB_HEAD_REF")?.takeIf { it.isNotEmpty() } ?: System.getenv("GITHUB_REF_NAME")) ?: "local"
        manifestPlaceholders["receptorBuilt"] = LocalDate.now().toString()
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

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    sourceSets.getByName("main").kotlin.srcDir("../modules/shared/src/main/kotlin")
    sourceSets.getByName("main").res.srcDir("../modules/shared/src/main/res")

    packaging {
        resources.excludes += setOf("META-INF/INDEX.LIST", "META-INF/*.kotlin_module", "META-INF/io.netty.versions.properties")
    }
}

dependencies {
    implementation(project(":server"))
    implementation(libs.coroutines.android)
    testImplementation(libs.kotlin.test)
}

tasks.withType<Test>().configureEach {
    val declaration = project.file("src/main/res/raw/module.json")
    val protocol = rootProject.file("../../protocol/modules.json")
    inputs.files(declaration, protocol).withPathSensitivity(PathSensitivity.RELATIVE)
    systemProperty("code.declaration", declaration.path)
    systemProperty("code.protocol", protocol.path)
}
