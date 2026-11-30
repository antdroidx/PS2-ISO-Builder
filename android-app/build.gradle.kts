plugins { id("com.android.application") }
repositories { google(); mavenCentral() }
android {
    namespace = "org.ps2isobuilder.android"
    compileSdk = 36
    buildToolsVersion = "36.0.0"
    defaultConfig {
        applicationId = "org.ps2isobuilder.android"
        minSdk = 26
        targetSdk = 36
        versionCode = 4
        versionName = "0.4.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    signingConfigs {
        create("development") {
            storeFile = file(System.getenv("PS2_ISO_KEYSTORE") ?: "${System.getProperty("user.home")}/.android/ps2-iso-builder-development.keystore")
            storePassword = "android"; keyAlias = "androiddebugkey"; keyPassword = "android"
        }
    }
    buildTypes {
        release { signingConfig = signingConfigs.getByName("development"); isMinifyEnabled = false }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_21; targetCompatibility = JavaVersion.VERSION_21 }
    sourceSets.getByName("main").assets.srcDir(layout.buildDirectory.dir("generated/licenses").get().asFile)
}
val licenseAssets by tasks.registering(Sync::class) {
    from(rootProject.file("LICENSE"), rootProject.file("THIRD_PARTY_NOTICES.md"), rootProject.file("LICENSES/Apache-2.0.txt"), rootProject.file("docs/PATCH_FORMAT.md"), rootProject.file("examples/install.txt"))
    into(layout.buildDirectory.dir("generated/licenses"))
}
tasks.named("preBuild") { dependsOn(licenseAssets) }
dependencies {
    implementation(project(":core"))
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
}
