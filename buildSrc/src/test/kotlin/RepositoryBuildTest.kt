/* SPDX-License-Identifier: GPL-3.0-or-later */
import java.io.File
import org.gradle.testkit.runner.GradleRunner
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Opt-in native packaging test; requires the exported SDK and Android platform, not a device. */
class RepositoryBuildTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun `real Gradle tasks sign all providers plus a fixture without collisions or stale packages`() {
        val source = File(System.getProperty("repositoryRoot"))
        val workspace = temporary.newFolder("workspace")
        listOf("buildSrc", "plugins", "shared", "LICENSES").forEach { directory ->
            val from = File(source, directory)
            from.walkTopDown().onEnter { it.name !in setOf("build", ".gradle", ".kotlin") }.filter(File::isFile).forEach {
                it.copyTo(File(workspace, "$directory/${it.relativeTo(from)}").also { destination -> destination.parentFile.mkdirs() })
            }
        }
        listOf("build.gradle.kts", "settings.gradle.kts", "gradle.properties", "LICENSE", "NOTICE.md").forEach {
            File(source, it).copyTo(File(workspace, it))
        }
        File(source, "local.properties").takeIf(File::isFile)?.copyTo(File(workspace, "local.properties"))
        // The duplicate is packaging-only: no fake provider is installed or added to the real repo.
        val fixture = File(workspace, "plugins/catalog-fixture")
        File(workspace, "plugins/quranicaudio").copyRecursively(fixture)
        val manifestFile = File(fixture, "src/main/resources/plugin.json")
        val manifest = PluginRepository.readJson(manifestFile).toMutableMap()
        manifest["pluginId"] = "io.github.test.catalog_fixture"
        manifest["name"] = "Catalog Fixture"
        PluginRepository.writeJson(manifestFile, manifest)
        File(workspace, "settings.gradle.kts").appendText("\ninclude(\":catalog-fixture\")\nproject(\":catalog-fixture\").projectDir = file(\"plugins/catalog-fixture\")\n")
        val sdk = File(System.getProperty("pluginSdkJar"))
        require(sdk.isFile) { "Provide the SDK via PLUGIN_SDK_JAR / -PpluginSdkJar or .sdk/wizestream-plugin-api.jar" }
        val runner = GradleRunner.create()
            .withGradleInstallation(File(System.getProperty("gradleInstallation")))
            .withProjectDir(workspace)
            .withArguments("--max-workers=2", "--gradle-user-home", System.getProperty("gradleUserHome"),
                "-PpluginSdkJar=${sdk.absolutePath}", "generateSigningKey", "repositoryIndex", "prepareUpgradeTest")
        runner.build()
        val repo = File(workspace, "build/repo")
        val keyFile = File(workspace, ".keys/signing-key.pk8")
        val key = keyFile.readBytes()
        File(repo, "stale.ppp").writeText("old")
        runner.build()
        assertArrayEquals(key, keyFile.readBytes())
        assertFalse(File(repo, "stale.ppp").exists())
        @Suppress("UNCHECKED_CAST")
        val entries = PluginRepository.readJson(File(repo, "index.json"))["plugins"] as List<Map<String, Any?>>
        // Alukah is an opt-in prototype; this runner exercises the default release catalog.
        val expectedPackages = File(workspace, "plugins").listFiles().orEmpty().filter {
            it.name != "alukah" && File(it, "src/main/resources/plugin.json").isFile
        }.map { provider ->
            val providerManifest = PluginRepository.readJson(File(provider, "src/main/resources/plugin.json"))
            "${provider.name}-${providerManifest["versionCode"]}.ppp"
        }.toSet()
        assertEquals(expectedPackages, entries.map { it["package"] }.toSet())
        entries.forEach { PluginRepository.verify(it, File(repo, it["package"] as String)) }
        val quranicAudio = entries.single { it["pluginId"] == "io.github.yshalsager.wizestream.quranicaudio" }
        val qa = File(workspace, "build/qa/upgrade")
        val versions = listOf("baseline", "upgrade", "wrong-publisher").map { case ->
            @Suppress("UNCHECKED_CAST")
            val entry = (PluginRepository.readJson(File(qa, "$case/index.json"))["plugins"] as List<Map<String, Any?>>).single()
            PluginRepository.verifyRepository(File(qa, case), entry["publicKey"] as String)
            java.util.zip.ZipFile(File(qa, "$case/${entry["package"]}")).use { zip ->
                java.util.zip.ZipFile(File(repo, quranicAudio["package"] as String)).use { original ->
                    assertArrayEquals(original.getInputStream(original.getEntry("classes.dex")).readBytes(), zip.getInputStream(zip.getEntry("classes.dex")).readBytes())
                }
            }
            entry
        }
        val baseline = (quranicAudio["versionCode"] as Number).toInt()
        assertEquals((baseline..baseline + 2).toList(), versions.map { it["versionCode"] })
        assertEquals(versions[0]["publicKey"], versions[1]["publicKey"])
        assertNotEquals(versions[0]["publicKey"], versions[2]["publicKey"])
    }
}
