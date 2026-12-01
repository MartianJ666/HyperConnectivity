plugins { id("com.android.application"); id("org.jetbrains.kotlin.plugin.compose") }

android {
    namespace = "local.tabletshare"
    compileSdk = 37
    defaultConfig {
        applicationId = "com.quastars.xmconnect"
        minSdk = 31
        targetSdk = 32
        versionCode = 23
        versionName = "1.0.0"
    }
    sourceSets.getByName("main") {
        manifest.srcFile("../AndroidManifest.xml")
        java.srcDirs("../src", "src/main/kotlin")
        res.srcDirs("../res")
        assets.srcDirs("../assets")
        jniLibs.srcDirs("../native-local/lib")
    }
    // Debug uses the developer's own Android debug key. Release keys stay outside Git.
    val releaseKeystore = providers.environmentVariable("XMCONNECT_KEYSTORE").orNull
    val productionSigning = if (!releaseKeystore.isNullOrBlank()) signingConfigs.create("production") {
        storeFile = file(releaseKeystore)
        storePassword = providers.environmentVariable("XMCONNECT_STORE_PASSWORD").get()
        keyAlias = providers.environmentVariable("XMCONNECT_KEY_ALIAS").get()
        keyPassword = providers.environmentVariable("XMCONNECT_KEY_PASSWORD").get()
    } else null
    buildTypes.getByName("release") {
        isMinifyEnabled = false
        isDebuggable = false
        if (productionSigning != null) signingConfig = productionSigning
    }
    buildFeatures { compose = true }
    // Direct-distribution build; retain the tested compatibility target.
    lint { disable += "ExpiredTargetSdkVersion" }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    packaging { jniLibs.useLegacyPackaging = true }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11) } }
dependencies {
    implementation("top.yukonga.miuix.kmp:miuix-ui-android:0.9.4")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.0")
    implementation("org.jetbrains.compose.foundation:foundation-android:1.12.0")
}
