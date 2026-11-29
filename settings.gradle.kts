pluginManagement { repositories { google(); gradlePluginPortal(); mavenCentral() } }
plugins { id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0" }
rootProject.name = "PS2-ISO-Builder"
include(":core")
if (providers.gradleProperty("includeAndroid").orNull == "true") include(":android-app")
