/* SPDX-License-Identifier: GPL-3.0-or-later */
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermission
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PluginRepositoryTest {
    @get:Rule val temporary = TemporaryFolder()
    private val privateFile get() = File(temporary.root, "keys/private.pk8")
    private val publicFile get() = File(temporary.root, "keys/public.der")

    private fun pkg(slug: String, extra: String? = null, version: Number = 1): File {
        val file = File(temporary.root, "$slug-1.ppp")
        val manifest = mapOf(
            "pluginId" to "io.github.test.$slug", "name" to slug, "versionCode" to version,
            "versionName" to "1.0", "entryClass" to "example.$slug.Plugin", "author" to "Test",
            "host" to "wizestream", "apiVersion" to "2.0", "minHostVersionCode" to 1052002,
            "minAndroidSdk" to 24, "requiredCapabilities" to listOf("profile-preferences")
        )
        val json = File(temporary.root, "$slug.json")
        PluginRepository.writeJson(json, manifest)
        ZipOutputStream(file.outputStream()).use { zip ->
            listOf("plugin.json" to json.readBytes(), "classes.dex" to byteArrayOf(1), "example/$slug/Plugin.class" to byteArrayOf(1))
                .plus(if (extra == null) emptyList() else listOf(extra to byteArrayOf(1))).forEach { (name, bytes) ->
                    zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry()
                }
        }
        return file
    }

    @Test fun `two signed providers aggregate and stale packages disappear`() {
        PluginRepository.generateKey(privateFile, publicFile)
        val packages = listOf(pkg("second"), pkg("first"))
        val artifacts = packages.map { PluginRepository.sign(it, privateFile, publicFile) to it }
        val destination = File(temporary.root, "repo").apply { mkdirs() }
        File(destination, "stale.ppp").writeText("old")
        PluginRepository.assemble("Tests", artifacts, destination)
        assertEquals(setOf("index.json", "first-1.ppp", "second-1.ppp"), destination.list()!!.toSet())
        val index = PluginRepository.readJson(File(destination, "index.json"))
        assertEquals(1, index["formatVersion"])
        @Suppress("UNCHECKED_CAST") val entries = index["plugins"] as List<Map<String, Any?>>
        assertEquals(listOf("first", "second"), entries.map { it["name"] })
        entries.forEach {
            assertEquals(32, Base64.getDecoder().decode(it["publicKey"] as String).size)
            PluginRepository.verify(it, File(destination, it["package"] as String))
        }
    }

    @Test fun `keys are reused and incomplete pairs cannot be replaced`() {
        PluginRepository.generateKey(privateFile, publicFile)
        val original = privateFile.readBytes()
        PluginRepository.generateKey(privateFile, publicFile)
        assertArrayEquals(original, privateFile.readBytes())
        if (Files.getFileStore(privateFile.toPath()).supportsFileAttributeView("posix")) {
            assertEquals(setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE), Files.getPosixFilePermissions(privateFile.toPath()))
        }
        publicFile.delete()
        assertThrows(IllegalArgumentException::class.java) { PluginRepository.generateKey(privateFile, publicFile) }
        assertArrayEquals(original, privateFile.readBytes())
    }

    @Test fun `mismatched signing keys fail`() {
        PluginRepository.generateKey(privateFile, publicFile)
        val otherPrivate = File(temporary.root, "other/private.pk8")
        val otherPublic = File(temporary.root, "other/public.der")
        PluginRepository.generateKey(otherPrivate, otherPublic)
        assertThrows(IllegalArgumentException::class.java) { PluginRepository.sign(pkg("first"), privateFile, otherPublic) }
    }

    @Test fun `tampered digest signature and metadata are rejected before staging changes`() {
        PluginRepository.generateKey(privateFile, publicFile)
        val pkg = pkg("first")
        val entry = PluginRepository.sign(pkg, privateFile, publicFile)
        val destination = File(temporary.root, "repo").apply { mkdirs() }
        File(destination, "existing").writeText("keep")
        listOf("sha256" to "00", "name" to "other", "signature" to Base64.getEncoder().encodeToString(ByteArray(64))).forEach { (key, value) ->
            assertThrows(IllegalArgumentException::class.java) { PluginRepository.assemble("Tests", listOf((entry + (key to value)) to pkg), destination) }
            assertEquals("keep", File(destination, "existing").readText())
        }
    }

    @Test fun `duplicate identities and filenames are rejected`() {
        PluginRepository.generateKey(privateFile, publicFile)
        val pkg = pkg("first")
        val entry = PluginRepository.sign(pkg, privateFile, publicFile)
        assertThrows(IllegalArgumentException::class.java) { PluginRepository.assemble("Tests", listOf(entry to pkg, entry to pkg), File(temporary.root, "repo")) }
    }

    @Test fun `repository verification pins the publisher and rejects stale packages and unsafe paths`() {
        PluginRepository.generateKey(privateFile, publicFile)
        val pkg = pkg("first")
        val entry = PluginRepository.sign(pkg, privateFile, publicFile)
        val destination = File(temporary.root, "repo")
        PluginRepository.assemble("Tests", listOf(entry to pkg), destination)
        val publisher = entry["publicKey"] as String
        PluginRepository.verifyRepository(destination, publisher)
        assertThrows(IllegalArgumentException::class.java) { PluginRepository.verifyRepository(destination, "wrong publisher") }
        File(destination, "stale.ppp").writeText("stale")
        assertThrows(IllegalArgumentException::class.java) { PluginRepository.verifyRepository(destination, publisher) }
        File(destination, "stale.ppp").delete()
        val index = PluginRepository.readJson(File(destination, "index.json"))
        PluginRepository.writeJson(File(destination, "index.json"), index + ("plugins" to listOf(entry + ("package" to "../outside.ppp"))))
        assertThrows(IllegalArgumentException::class.java) { PluginRepository.verifyRepository(destination, publisher) }
    }

    @Test fun `release continuity allows unchanged packages and upgrades but rejects overwritten versions and removals`() {
        PluginRepository.generateKey(privateFile, publicFile)
        val original = pkg("first")
        val entry = PluginRepository.sign(original, privateFile, publicFile)
        val published = File(temporary.root, "published")
        PluginRepository.assemble("Published", listOf(entry to original), published)
        val previous = File(published, "index.json")
        val publisher = entry["publicKey"] as String
        PluginRepository.verifyRepository(published, publisher, previous)
        val changed = pkg("first", extra = "changed.txt")
        val candidate = File(temporary.root, "candidate")
        PluginRepository.assemble("Candidate", listOf(PluginRepository.sign(changed, privateFile, publicFile) to changed), candidate)
        assertThrows(IllegalArgumentException::class.java) { PluginRepository.verifyRepository(candidate, publisher, previous) }
        val upgraded = pkg("first", version = 2)
        PluginRepository.assemble("Candidate", listOf(PluginRepository.sign(upgraded, privateFile, publicFile) to upgraded), candidate)
        PluginRepository.verifyRepository(candidate, publisher, previous)
        val oldIndex = PluginRepository.readJson(previous)
        val brokenPrevious = File(temporary.root, "invalid-previous.json")
        for (invalid in listOf(
            oldIndex + ("formatVersion" to 99),
            oldIndex + ("plugins" to emptyList<Map<String, Any?>>()),
            oldIndex + ("plugins" to listOf(entry, entry)),
            oldIndex + ("plugins" to listOf(entry - "sha256")),
            oldIndex + ("plugins" to listOf(entry + ("sha256" to "not a digest"))),
            oldIndex + ("plugins" to listOf(entry + ("versionCode" to 1.5))),
            oldIndex + ("plugins" to listOf(entry + ("publicKey" to "another publisher")))
        )) {
            PluginRepository.writeJson(brokenPrevious, invalid)
            assertThrows(IllegalArgumentException::class.java) { PluginRepository.verifyRepository(candidate, publisher, brokenPrevious) }
        }
        assertThrows(IllegalArgumentException::class.java) { PluginRepository.verifyRepository(published, publisher, File(candidate, "index.json")) }
        val other = pkg("second")
        PluginRepository.assemble("Candidate", listOf(PluginRepository.sign(other, privateFile, publicFile) to other), candidate)
        assertThrows(IllegalStateException::class.java) { PluginRepository.verifyRepository(candidate, publisher, previous) }
    }

    @Test fun `upgrade catalogs use disposable keys unchanged DEX and monotonic versions`() {
        PluginRepository.generateKey(privateFile, publicFile)
        val originalKey = privateFile.readBytes()
        val original = pkg("first")
        val originalBytes = original.readBytes()
        val destination = File(temporary.root, "qa")
        PluginRepository.prepareUpgradeTest(original, destination)
        fun entry(case: String): Map<String, Any?> {
            @Suppress("UNCHECKED_CAST")
            return (PluginRepository.readJson(File(destination, "$case/index.json"))["plugins"] as List<Map<String, Any?>>).single()
        }
        val baseline = entry("baseline")
        val upgrade = entry("upgrade")
        val wrong = entry("wrong-publisher")
        assertEquals(listOf(1, 2, 3), listOf(baseline, upgrade, wrong).map { it["versionCode"] })
        assertEquals(baseline["pluginId"], upgrade["pluginId"])
        assertEquals(baseline["publicKey"], upgrade["publicKey"])
        assertNotEquals(baseline["publicKey"], wrong["publicKey"])
        for (case in listOf("baseline", "upgrade", "wrong-publisher")) {
            val record = entry(case)
            PluginRepository.verifyRepository(File(destination, case), record["publicKey"] as String)
            java.util.zip.ZipFile(File(destination, "$case/${record["package"]}")).use { zip ->
                assertArrayEquals(byteArrayOf(1), zip.getInputStream(zip.getEntry("classes.dex")).readBytes())
            }
        }
        assertThrows(IllegalArgumentException::class.java) { PluginRepository.verifyRepository(File(destination, "wrong-publisher"), baseline["publicKey"] as String) }
        assertTrue(destination.walkTopDown().none { it.extension in setOf("pk8", "der") })
        assertArrayEquals(originalKey, privateFile.readBytes())
        assertArrayEquals(originalBytes, original.readBytes())
    }

    @Test fun `host namespaces and invalid version numbers are rejected`() {
        assertThrows(IllegalArgumentException::class.java) { PluginRepository.validatePackage(pkg("first", "kotlin/Unit.class")) }
        assertThrows(IllegalArgumentException::class.java) { PluginRepository.validatePackage(pkg("first", version = 1.5)) }
        assertThrows(IllegalArgumentException::class.java) { PluginRepository.validatePackage(pkg("first", version = 0)) }
    }
}
