import org.gradle.api.tasks.bundling.Jar

plugins {
    kotlin("jvm") version "2.4.0"
    application
}
group = "org.ncaanext"
version = "0.1.0"
repositories { mavenCentral() }
kotlin { jvmToolchain(21) }
application { mainClass.set("org.ncaanext.isobuilder.MainKt") }
dependencies { testImplementation("junit:junit:4.13.2") }
tasks.test {
    useJUnit(); testLogging { events("failed", "skipped") }
    val fixture = providers.environmentVariable("NEXT_UDF_AUDIT_FIXTURE")
    inputs.property("exportIndependentUdfFixture", fixture.isPresent)
    if (fixture.isPresent) outputs.file(fixture).withPropertyName("independentUdfFixture")
    if (providers.environmentVariable("PS2_GUI_PREVIEW").isPresent || providers.environmentVariable("NEXT_TEST_ORIGINAL_ISO").isPresent) {
        doNotTrackState("Opt-in GUI/full-disc tests use external local fixtures")
    }
}
tasks.jar { archiveClassifier.set("thin") }

val fatJar by tasks.registering(Jar::class) {
    archiveFileName.set("PS2-ISO-Builder-${project.version}.jar")
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    manifest { attributes["Main-Class"] = application.mainClass.get() }
    from(sourceSets.main.get().output)
    from(configurations.runtimeClasspath.get().map { if (it.isDirectory) it else zipTree(it) })
    exclude("META-INF/*.SF", "META-INF/*.RSA", "META-INF/*.DSA")
    dependsOn(tasks.classes)
}
val stagePackage by tasks.registering(Sync::class) {
    from(fatJar); into(layout.buildDirectory.dir("package-input"))
}
val packagePortable by tasks.registering(Exec::class) {
    dependsOn(stagePackage)
    val jdk = javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(21)) }
    val windows = System.getProperty("os.name").startsWith("Windows")
    executable(jdk.get().metadata.installationPath.file("bin/jpackage" + if (windows) ".exe" else "").asFile)
    args("--type", "app-image", "--name", "PS2-ISO-Builder", "--app-version", project.version,
        "--input", layout.buildDirectory.dir("package-input").get().asFile,
        "--main-jar", fatJar.get().archiveFileName.get(), "--main-class", application.mainClass.get(),
        "--dest", layout.buildDirectory.dir("portable").get().asFile,
        "--vendor", "NCAA NEXT", "--description", "PS2 ISO9660/UDF image creator",
        "--add-modules", "java.base,java.desktop,java.logging", "--java-options", "-Xmx512m")
    if (windows) args("--add-launcher", "PS2-ISO-Builder-CLI=${project.file("scripts/cli-launcher.properties")}")
    inputs.file("scripts/cli-launcher.properties")
    inputs.file(fatJar.flatMap { it.archiveFile }); outputs.dir(layout.buildDirectory.dir("portable"))
}
tasks.register<Zip>("portableZip") {
    dependsOn(packagePortable)
    archiveFileName.set("PS2-ISO-Builder-${project.version}-windows-x64.zip")
    destinationDirectory.set(layout.buildDirectory.dir("distributions"))
    from(layout.buildDirectory.dir("portable"))
    into("PS2-ISO-Builder") {
        from("README.md", "LICENSE", "THIRD_PARTY_NOTICES.md", "TEST_RESULTS.md", "PROVENANCE.md", "ROADMAP.md", "DEVELOPMENT_LOG.md", "scripts/PS2-ISO-Builder-CLI.bat")
        from("LICENSES") { into("LICENSES") }
    }
    doFirst { check(System.getProperty("os.name").startsWith("Windows")) { "This ZIP task packages Windows. Use fatJar on other systems." } }
}
