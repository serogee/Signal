import groovy.json.JsonSlurper

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.roborazzi)
}

/** A release gives these on the command line. */
val appVersionName = providers.gradleProperty("signal.versionName").getOrElse("0.1.0")
val appVersionCode = providers.gradleProperty("signal.versionCode").map(String::toInt).getOrElse(1)

/** From the Gradle file of this user, so the key is never in the project. Without it, a release is not signed. */
fun signing(name: String): String? = providers.gradleProperty("signal.signing.$name").orNull

/**
 * The values that Firebase reads from the app. Without google-services.json the app still builds, so that tests
 * need no Firebase project, but nobody can sign in.
 */
fun firebaseValues(): Map<String, String> {
    val file = file("google-services.json")
    if (!file.exists()) {
        return mapOf(
            "google_app_id" to "1:1:android:1",
            "google_api_key" to "missing",
            "project_id" to "demo-signal",
            "gcm_defaultSenderId" to "1",
            "default_web_client_id" to "",
        )
    }
    val json = JsonSlurper().parse(file) as Map<*, *>
    fun Any?.at(key: String): Any? = (this as Map<*, *>)[key]
    val project = json.at("project_info")
    val client = (json.at("client") as List<*>).first {
        it.at("client_info").at("android_client_info").at("package_name") == "io.github.serogee.signal"
    }
    val web = (client.at("oauth_client") as List<*>).firstOrNull { it.at("client_type") == 3 }
    return mapOf(
        "google_app_id" to client.at("client_info").at("mobilesdk_app_id") as String,
        "google_api_key" to (client.at("api_key") as List<*>).first().at("current_key") as String,
        "project_id" to project.at("project_id") as String,
        "gcm_defaultSenderId" to project.at("project_number") as String,
        "default_web_client_id" to (web?.at("client_id") as String?).orEmpty(),
    )
}

android {
    namespace = "io.github.serogee.signal"
    compileSdk = 37

    defaultConfig {
        applicationId = "io.github.serogee.signal"
        minSdk = 26
        targetSdk = 36
        versionCode = appVersionCode
        versionName = appVersionName
        firebaseValues().forEach { (name, value) -> resValue("string", name, value) }
        resValue("bool", "is_test_version", "true")
    }

    signing("storeFile")?.let { store ->
        signingConfigs.create("release") {
            storeFile = file(store)
            storePassword = signing("storePassword")
            keyAlias = signing("keyAlias")
            keyPassword = signing("keyPassword")
        }
        buildTypes.getByName("release") { signingConfig = signingConfigs.getByName("release") }
    }

    buildTypes {
        getByName("release") { resValue("bool", "is_test_version", "false") }
        // npm run app:dev installs this one. Android runs a debug app without its optimizations, so it moves slowly.
        create("phone") {
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
    }

    buildFeatures {
        compose = true
        resValues = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                // The contract files are written by the server tests.
                it.systemProperty("contract", rootDir.resolve("../contract").path)
                it.systemProperty("robolectric.pixelCopyRenderMode", "hardware")
                it.maxHeapSize = "2g"
            }
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services)
    implementation(libs.google.id)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.play.services)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)

    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.auth)
    implementation(libs.firebase.firestore)
    implementation(libs.firebase.messaging)

    testImplementation(kotlin("test-junit"))
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
