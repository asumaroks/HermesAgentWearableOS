import java.net.URI

plugins {
    id("com.android.application")
    kotlin("android")
    id("org.jetbrains.kotlin.plugin.compose")
}
val playPrivacyUrl = providers.environmentVariable("HERMES_PRIVACY_URL").orElse("")
val playReportUrl = providers.environmentVariable("HERMES_REPORT_URL").orElse("")
val playSupportEmail = providers.environmentVariable("HERMES_SUPPORT_EMAIL").orElse("")
fun quoted(value: String) = "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r") + "\""
android {
    namespace = "dev.sumarok.hermeswear"
    compileSdk = 35
    defaultConfig {
        applicationId = "dev.sumarok.hermeswear"
        minSdk = 30
        targetSdk = 35
        versionCode = 7
        versionName = "0.2.0"
        buildConfigField("String", "PRIVACY_URL", quoted(playPrivacyUrl.get()))
        buildConfigField("String", "REPORT_URL", quoted(playReportUrl.get()))
        buildConfigField("String", "SUPPORT_EMAIL", quoted(playSupportEmail.get()))
        buildConfigField("boolean", "ALLOW_INSECURE_HTTP", "false")
        buildConfigField("boolean", "ALLOW_MANUAL_TOKEN", "false")
        manifestPlaceholders["hermesCleartextTraffic"] = "false"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }
    val signingPath = providers.environmentVariable("HERMES_KEYSTORE").orNull
    if (signingPath != null) {
        signingConfigs.create("production") {
            storeFile = file(signingPath)
            storePassword = providers.environmentVariable("HERMES_STORE_PASSWORD").orNull
            keyAlias = providers.environmentVariable("HERMES_KEY_ALIAS").orNull
            keyPassword = providers.environmentVariable("HERMES_KEY_PASSWORD").orNull
        }
        buildTypes.getByName("release").signingConfig = signingConfigs.getByName("production")
    }
    buildTypes.getByName("release") { isMinifyEnabled = true; proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro") }
    buildTypes.getByName("debug") {
        buildConfigField("boolean", "ALLOW_INSECURE_HTTP", "true")
        buildConfigField("boolean", "ALLOW_MANUAL_TOKEN", "true")
        manifestPlaceholders["hermesCleartextTraffic"] = "true"
    }
    buildTypes.create("releaseVerification") {
        initWith(buildTypes.getByName("release"))
        applicationIdSuffix = ".verification"
        versionNameSuffix = "-verification"
        signingConfig = signingConfigs.getByName("debug")
        matchingFallbacks += "release"
        buildConfigField("boolean", "ALLOW_INSECURE_HTTP", "true")
        buildConfigField("boolean", "ALLOW_MANUAL_TOKEN", "true")
        manifestPlaceholders["hermesCleartextTraffic"] = "true"
    }
    packaging.resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
}
val validatePlayRelease = tasks.register("validatePlayRelease") {
    doLast {
        if (providers.gradleProperty("hermes.verifyUnsignedRelease").orNull != "true") {
            val required = listOf("HERMES_KEYSTORE", "HERMES_STORE_PASSWORD", "HERMES_KEY_ALIAS", "HERMES_KEY_PASSWORD", "HERMES_PRIVACY_URL", "HERMES_REPORT_URL", "HERMES_SUPPORT_EMAIL")
            val missing = required.filter { providers.environmentVariable(it).orNull.isNullOrBlank() }
            check(missing.isEmpty()) { "Missing publication configuration: ${missing.joinToString()}. Unsigned verification artifacts cannot be uploaded to Google Play." }
            listOf(playPrivacyUrl.get(), playReportUrl.get()).forEach { address ->
                val uri = URI(address)
                check(uri.scheme == "https" && !uri.host.isNullOrBlank() && uri.userInfo == null && uri.fragment == null) { "Publication URLs must use HTTPS without embedded credentials" }
            }
            check(playSupportEmail.get().matches(Regex("[^\\s@]+@[^\\s@]+\\.[^\\s@]+"))) { "Invalid support email" }
        }
    }
}
tasks.matching { it.name == "assembleRelease" || it.name == "bundleRelease" || it.name == "packageRelease" }.configureEach {
    dependsOn(validatePlayRelease)
}
dependencies {
    implementation(project(":core"))
    implementation(platform("androidx.compose:compose-bom:2025.03.01"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.fragment:fragment-ktx:1.8.6")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.wear.compose:compose-material:1.4.1")
    implementation("androidx.wear:wear-ongoing:1.1.0")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.webkit:webkit:1.13.0")
    implementation("com.google.android.gms:play-services-code-scanner:16.1.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.code.gson:gson:2.12.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.1")
    androidTestImplementation(platform("androidx.compose:compose-bom:2025.03.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:rules:1.6.1")
    androidTestImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
