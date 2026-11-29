plugins { kotlin("jvm") }
repositories { mavenCentral() }
kotlin {
    jvmToolchain(21)
    sourceSets.main {
        kotlin.srcDir("../src/main/kotlin")
        kotlin.include("com/armsx2/next/**", "org/ncaanext/isobuilder/IsoProject.kt")
    }
}
sourceSets.main { resources.srcDir("../src/main/resources") }
