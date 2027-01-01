plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.example.vidora"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.example.vidora"
        minSdk = 24
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
        buildConfigField("String", "YT_API_KEY", "\"${project.property("YT_API_KEY")}\"")
        listOf("FIREBASE_API_KEY", "FIREBASE_DB_URL").forEach {
            buildConfigField("String", it, "\"${project.findProperty(it) ?: ""}\"")
        }
    }
    buildFeatures { buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("com.pierfrancescosoffritti.androidyoutubeplayer:core:13.0.0")
    implementation("io.coil-kt:coil:2.7.0")
}
