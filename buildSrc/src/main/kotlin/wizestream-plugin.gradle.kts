/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 * Packaging adapted from WizeStream-Plugin-Template 9e9556c6 and PipePipePluginTemplate 91950887.
 */
import java.io.File
import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension

plugins {
    `java-library`
    id("org.jetbrains.kotlin.jvm")
}

repositories {
    google()
    if (System.getenv("GITHUB_ACTIONS") == "true") {
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
    }
    mavenCentral()
    maven("https://jitpack.io")
}

extensions.configure<KotlinJvmProjectExtension> {
    jvmToolchain(21)
    sourceSets.named("main") { kotlin.srcDir(rootProject.file("shared/src/main/kotlin")) }
    sourceSets.named("test") { kotlin.srcDir(rootProject.file("shared/src/test/kotlin")) }
}
val sdkJar = rootProject.file(
    providers.gradleProperty("pluginSdkJar").orElse(providers.environmentVariable("PLUGIN_SDK_JAR"))
        .orElse(".sdk/wizestream-plugin-api.jar").get()
)
val desugarConfig by configurations.creating
val d8Tool by configurations.creating

dependencies {
    compileOnly(files(sdkJar))
    compileOnly("org.jetbrains.kotlin:kotlin-stdlib:2.3.21")
    compileOnly("com.github.TeamNewPipe:nanojson:${property("nanojsonVersion")}")
    compileOnly("org.jsoup:jsoup:${property("jsoupVersion")}")
    compileOnly("org.apache.commons:commons-lang3:${property("lang3Version")}")
    compileOnly("com.github.spotbugs:spotbugs-annotations:${property("spotbugsVersion")}")
    desugarConfig("com.android.tools:desugar_jdk_libs_configuration_nio:${property("desugarJdkLibsVersion")}")
    d8Tool("com.android.tools:r8:${property("r8Version")}")
    testImplementation("junit:junit:4.13.2")
}
configurations.testImplementation { extendsFrom(configurations.compileOnly.get()) }

tasks.named<ProcessResources>("processResources") {
    from(rootProject.file("LICENSE"))
    from(rootProject.file("NOTICE.md"))
    from(rootProject.file("LICENSES")) { into("LICENSES") }
}

val manifestFile = file("src/main/resources/plugin.json")
val manifest = PluginRepository.readJson(manifestFile)
PluginRepository.validateManifest(manifest)

val verifySdk by tasks.registering {
    doLast {
        require(sdkJar.isFile) {
            "Missing SDK: set PLUGIN_SDK_JAR / -PpluginSdkJar or place wizestream-plugin-api.jar in .sdk/. " +
                "Optional: mise run sdk can export it if you have app source."
        }
    }
}
tasks.named("compileKotlin") { dependsOn(verifySdk) }
tasks.named("compileJava") { dependsOn(verifySdk) }

tasks.withType<Jar>().configureEach {
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
}

val extractDesugarConfig by tasks.registering(Copy::class) {
    from({ zipTree(desugarConfig.singleFile) }) {
        include("META-INF/desugar/d8/desugar.json")
        eachFile { path = name }
    }
    includeEmptyDirs = false
    into(layout.buildDirectory.dir("desugar"))
}
val pluginJar = tasks.named<Jar>("jar").flatMap { it.archiveFile }
val dexDirectory = layout.buildDirectory.dir("dex")
val minSdk = providers.gradleProperty("pluginMinSdk").map(String::toInt)
val platform = providers.gradleProperty("androidPlatform")

val dex by tasks.registering(JavaExec::class) {
    dependsOn(tasks.named("jar"), extractDesugarConfig)
    classpath = d8Tool
    mainClass.set("com.android.tools.r8.D8")
    maxHeapSize = "1024m"
    jvmArgs("-XX:ActiveProcessorCount=2")
    inputs.file(pluginJar)
    inputs.files(configurations.compileClasspath)
    inputs.property("minSdk", minSdk)
    inputs.property("platform", platform)
    inputs.file(layout.buildDirectory.file("desugar/desugar.json"))
    outputs.dir(dexDirectory)
    doFirst {
        require(minSdk.get() == 23) { "Native DEX must match the host API-23 compiler profile" }
        val local = Properties().apply {
            rootProject.file("local.properties").takeIf(File::isFile)?.inputStream()?.use(::load)
        }
        val sdkRoot = local.getProperty("sdk.dir")
            ?: providers.environmentVariable("ANDROID_HOME").orNull
            ?: providers.environmentVariable("ANDROID_SDK_ROOT").orNull
            ?: error("Set ANDROID_HOME or sdk.dir in local.properties")
        val androidJar = File(sdkRoot, "platforms/${platform.get()}/android.jar")
        require(androidJar.isFile) { "Install ${platform.get()} in the Android SDK" }
        val output = dexDirectory.get().asFile
        project.delete(output)
        output.mkdirs()
        val command = mutableListOf(
            "--release", "--min-api", minSdk.get().toString(),
            "--lib", androidJar.absolutePath,
            "--desugared-lib", layout.buildDirectory.file("desugar/desugar.json").get().asFile.absolutePath,
            "--output", output.absolutePath
        )
        configurations.compileClasspath.get().files.sortedBy(File::getAbsolutePath).forEach {
            command += listOf("--classpath", it.absolutePath)
        }
        command += pluginJar.get().asFile.absolutePath
        setArgs(command)
    }
}

val pluginPackage by tasks.registering(Zip::class) {
    group = "plugin"
    description = "Build this provider's unsigned native .ppp"
    dependsOn(dex)
    archiveFileName.set("${project.name}-${manifest["versionCode"]}.ppp")
    destinationDirectory.set(layout.buildDirectory.dir("plugin"))
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
    from({ zipTree(pluginJar.get().asFile) }) { exclude("META-INF/MANIFEST.MF") }
    from(dexDirectory) { include("classes*.dex") }
    doLast { PluginRepository.validatePackage(archiveFile.get().asFile) }
}

tasks.register("repositoryEntry") {
    group = "plugin"
    dependsOn(pluginPackage)
    mustRunAfter(rootProject.tasks.named("generateSigningKey"))
    doNotTrackState("Private signing keys must never enter Gradle's build cache")
    doLast {
        val privateFile = rootProject.file(providers.gradleProperty("pluginSigningKey").orElse(".keys/signing-key.pk8").get())
        val publicFile = rootProject.file(providers.gradleProperty("pluginPublicKey").orElse(".keys/public-key.der").get())
        val entry = PluginRepository.sign(pluginPackage.get().archiveFile.get().asFile, privateFile, publicFile)
        PluginRepository.writeJson(layout.buildDirectory.file("plugin/entry.json").get().asFile, entry)
    }
}

tasks.withType<Test>().configureEach {
    maxParallelForks = 1
    testLogging { events("failed", "skipped") }
}
tasks.named<Test>("test") { exclude("**/*LiveTest.class") }
tasks.register<Test>("liveTest") {
    description = "Opt-in upstream checks (not part of check)"
    group = "verification"
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    include("**/*LiveTest.class")
    outputs.upToDateWhen { false }
}
