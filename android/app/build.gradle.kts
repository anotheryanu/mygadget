import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
}

val localProps = Properties().apply {
    val localFile = rootProject.file("local.properties")
    if (localFile.exists()) {
        localFile.inputStream().use { load(it) }
    }
}

fun resolveBaseUrl(vararg candidates: String?, fallback: String): String {
    val raw = candidates.firstOrNull { !it.isNullOrBlank() }?.trim() ?: fallback
    return if (raw.endsWith("/")) raw else "$raw/"
}

val debugApiBaseUrl = resolveBaseUrl(
    localProps.getProperty("MYGADGET_API_BASE_URL_DEBUG"),
    project.findProperty("MYGADGET_API_BASE_URL_DEBUG") as String?,
    project.findProperty("MYGADGET_API_BASE_URL") as String?,
    fallback = "http://10.0.2.2/mygadget-api/"
)

val releaseApiBaseUrl = resolveBaseUrl(
    localProps.getProperty("MYGADGET_API_BASE_URL_RELEASE"),
    project.findProperty("MYGADGET_API_BASE_URL_RELEASE") as String?,
    System.getenv("MYGADGET_API_BASE_URL_RELEASE"),
    fallback = "https://api.mygadget.example/mygadget-api/"
)

android {
    namespace = "com.mygadget.app"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.mygadget.app"
        minSdk = 24
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildFeatures {
        buildConfig = true
    }

    buildTypes {
        debug {
            buildConfigField("String", "API_BASE_URL", "\"$debugApiBaseUrl\"")
        }
        release {
            buildConfigField("String", "API_BASE_URL", "\"$releaseApiBaseUrl\"")
            optimization {
                enable = true
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    implementation("com.squareup.retrofit2:retrofit:2.11.0")
    implementation("com.squareup.retrofit2:converter-gson:2.11.0")

    // OkHttp logging
    implementation("com.squareup.okhttp3:logging-interceptor:4.12.0")

    // Glide
    implementation("com.github.bumptech.glide:glide:4.16.0")
    annotationProcessor("com.github.bumptech.glide:compiler:4.16.0")

    // EncryptedSharedPreferences
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    // Membaca orientasi EXIF sebelum kompresi gambar produk
    implementation("androidx.exifinterface:exifinterface:1.3.6")
    // ViewModel + LiveData
    implementation("androidx.lifecycle:lifecycle-viewmodel:2.8.7")
    implementation("androidx.lifecycle:lifecycle-livedata:2.8.7")

    // RecyclerView
    implementation("androidx.recyclerview:recyclerview:1.3.2")

    // SwipeRefreshLayout
    implementation("androidx.swiperefreshlayout:swiperefreshlayout:1.1.0")
    implementation(libs.activity.ktx)
    implementation(libs.appcompat)
    implementation(libs.constraintlayout)
    implementation(libs.material)
    testImplementation(libs.junit)
    androidTestImplementation(libs.espresso.core)
    androidTestImplementation(libs.ext.junit)

}

configurations.all {
    resolutionStrategy {
        force("androidx.security:security-crypto:1.1.0-alpha06")
    }
}