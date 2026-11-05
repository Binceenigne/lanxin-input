plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "me.djyx.modularime"
    compileSdk = 35
    ndkVersion = "27.2.12479018"
    defaultConfig {
        applicationId = "me.djyx.modularime"
        minSdk = 28
        targetSdk = 35
        versionCode = 10110
        versionName = "1.1.0-beta10"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
        externalNativeBuild { cmake { cppFlags += listOf("-std=c++17") } }
    }
    buildTypes {
        debug { isDebuggable = true }
        release {
            isMinifyEnabled = false // JNI DTO names are part of the ABI; see proguard-rules.pro.
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt"); version = "3.22.1" } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { buildConfig = true }
    packaging { jniLibs { useLegacyPackaging = false } }
    // A separate source tree retains schema dictionaries and metadata while omitting large packs.
    sourceSets.getByName("main").assets.setSrcDirs(listOf(layout.buildDirectory.dir("generated/slimAssets")))
    sourceSets.getByName("androidTest").assets.srcDir(layout.buildDirectory.dir("generated/resourceTestFixtures"))
}
dependencies {
    implementation(project(":core"))
    implementation("androidx.activity:activity-ktx:1.10.1")
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("com.github.Justson.AgentWeb:agentweb-core:5.1.7-androidx")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation(files("libs/sherpa-onnx.aar"))
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.mlkit:digital-ink-recognition:19.0.0")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:rules:1.6.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
}
val verifyPacks by tasks.registering {
    doLast {
        check(file("../third_party/src/octagram/src/grammar_module.cc").isFile) { "Missing Octagram. Run python tools/prepare.py" }
        val required = listOf("src/main/assets/resource-downloads.json", "src/main/assets/associations.tsv", "src/main/assets/association-pack.json", "../third_party/src/librime/src/rime_api.h", "src/main/assets/rime/PACK.json", "libs/sherpa-onnx.aar", "src/main/assets/speech/PACK.json", "src/main/assets/speech/tokens.txt", "src/main/assets/speech/SenseVoice-MODEL_LICENSE.txt", "src/main/assets/settings/index.html", "src/main/assets/settings/app.js", "src/main/assets/settings/app.css")
        required.forEach { check(file(it).isFile) { "Missing $it. Run: python3 tools/prepare.py" } }
        check(file("src/main/assets/resource-downloads.json").readText() == file("../third_party/resource-downloads.lock.json").readText()) { "Download metadata differs from pinned lock" }
    }
}
val stageRuntimeAssets by tasks.registering(Sync::class) {
    from("src/main/assets")
    exclude("rime/cn_dicts/**", "rime/*.gram", "speech/*.onnx")
    into(layout.buildDirectory.dir("generated/slimAssets"))
    // A private beta credential is supplied locally, never checked into source control.
    val betaFile = rootProject.file(".dev/beta-enrollment.json")
    if (betaFile.isFile) from(betaFile) { rename { "beta-enrollment.json" } }
}
tasks.named("preBuild") { dependsOn(verifyPacks, stageRuntimeAssets) }
val stageResourceTestFixtures by tasks.registering(Sync::class) {
    // Official pinned dictionary fixture bytes are test-APK-only, never main runtime assets.
    from("src/main/assets/rime/cn_dicts") { into("resources/rime/cn_dicts") }
    include("**/*.dict.yaml")
    into(layout.buildDirectory.dir("generated/resourceTestFixtures"))
}
tasks.matching { it.name == "preDebugAndroidTestBuild" }.configureEach { dependsOn(stageResourceTestFixtures) }
