plugins {
    `kotlin-dsl`
}

repositories {
    google()
    gradlePluginPortal()
    mavenCentral()
}

dependencies {
    implementation("org.jetbrains.kotlin:kotlin-gradle-plugin:2.3.21")
    testImplementation("junit:junit:4.13.2")
    testImplementation(gradleTestKit())
}

kotlin { jvmToolchain(21) }

tasks.named<Test>("test") { exclude("**/RepositoryBuildTest.class") }
tasks.register<Test>("repositoryBuildTest") {
    group = "verification"
    description = "Opt-in native packaging/signing/catalog integration for all providers plus a fixture"
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    include("**/RepositoryBuildTest.class")
    maxParallelForks = 1
    systemProperty("repositoryRoot", rootDir.parentFile.absolutePath)
    systemProperty("gradleInstallation", gradle.gradleHomeDir!!.absolutePath)
    systemProperty("gradleUserHome", gradle.gradleUserHomeDir.absolutePath)
    systemProperty("pluginSdkJar", providers.gradleProperty("pluginSdkJar")
        .orElse(providers.environmentVariable("PLUGIN_SDK_JAR"))
        .map { rootDir.parentFile.resolve(it).absolutePath }
        .orElse(rootDir.parentFile.resolve(".sdk/wizestream-plugin-api.jar").absolutePath).get())
    outputs.upToDateWhen { false }
}
