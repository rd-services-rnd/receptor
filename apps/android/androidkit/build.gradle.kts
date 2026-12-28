plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "app.receptor.androidkit"
    compileSdk = 37

    defaultConfig {
        minSdk = 34
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    api(project(":shell"))
    testImplementation(libs.kotlin.test)
}
