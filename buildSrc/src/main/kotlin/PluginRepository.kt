/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 * Adapted from WizeStream-Plugin-Template 9e9556c6 and PipePipePluginTemplate 91950887.
 */
import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.PosixFilePermissions
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import javax.imageio.ImageIO

object PluginRepository {
    private val catalogFields = listOf(
        "pluginId", "name", "versionCode", "versionName", "host", "apiVersion", "author",
        "description", "minHostVersionCode", "minAndroidSdk", "requiredCapabilities"
    )
    private val publicPrefix = byteArrayOf(0x30, 0x2a, 0x30, 0x05, 0x06, 0x03, 0x2b, 0x65, 0x70, 0x03, 0x21, 0x00)

    @Suppress("UNCHECKED_CAST")
    fun readJson(file: File): Map<String, Any?> = JsonSlurper().parse(file) as Map<String, Any?>

    fun writeJson(file: File, value: Any) {
        file.parentFile.mkdirs()
        file.writeText(JsonOutput.prettyPrint(JsonOutput.toJson(value)) + "\n")
    }

    fun validateManifest(manifest: Map<String, Any?>) {
        val id = manifest["pluginId"] as? String ?: error("Missing pluginId")
        require(id.length <= 128 && Regex("[a-z][a-z0-9_]*(\\.[a-z0-9_]+)+").matches(id)) { "Invalid pluginId" }
        listOf("name", "author", "versionName", "entryClass").forEach {
            require((manifest[it] as? String)?.isNotBlank() == true) { "Missing $it" }
        }
        require(Regex("[A-Za-z_$][A-Za-z0-9_$]*(\\.[A-Za-z_$][A-Za-z0-9_$]*)+").matches(manifest["entryClass"] as String)) { "Invalid entryClass" }
        require(manifest["host"] == "wizestream" && manifest["apiVersion"] == "2.0") { "Native WizeStream API 2.0 required" }
        listOf("versionCode", "minHostVersionCode", "minAndroidSdk").forEach {
            val number = manifest[it] as? Number ?: error("Missing $it")
            require(number.toDouble() == number.toInt().toDouble() && number.toInt() > 0) { "Invalid $it" }
        }
        require((manifest["minAndroidSdk"] as Number).toInt() >= 24) { "External plugins require Android API 24" }
        val capabilities = manifest["requiredCapabilities"] as? List<*> ?: error("Missing requiredCapabilities")
        require(capabilities.all { it == "profile-preferences" }) { "Unknown required capability" }
    }

    fun validatePackage(pkg: File): Map<String, Any?> = ZipFile(pkg).use { zip ->
        val entries = zip.entries().asSequence().toList()
        require(entries.map { it.name }.distinct().size == entries.size) { "Duplicate ZIP entries" }
        val manifestEntry = requireNotNull(zip.getEntry("plugin.json")) { "Missing plugin.json" }
        @Suppress("UNCHECKED_CAST")
        val manifest = zip.getInputStream(manifestEntry).use { JsonSlurper().parse(it) as Map<String, Any?> }
        validateManifest(manifest)
        require(zip.getEntry("classes.dex")?.size?.let { it > 0 } == true) { "Missing classes.dex" }
        require(zip.getEntry((manifest["entryClass"] as String).replace('.', '/') + ".class") != null) { "Missing entry class" }
        val forbidden = listOf("org/schabi/newpipe/", "kotlin/", "org/jsoup/", "com/grack/nanojson/", "org/apache/commons/")
        require(entries.none { entry -> forbidden.any(entry.name::startsWith) }) { "Plugin package includes host-provided classes" }
        (manifest["icon"] as? String)?.let { path ->
            require(path.isNotBlank() && !path.startsWith('/') && '\\' !in path && path.split('/').none { it == ".." }) { "Invalid icon path" }
            val image = requireNotNull(zip.getEntry(path)) { "Missing declared icon" }
            require(image.size in 1..256L * 1024) { "Icon must be at most 256 KiB" }
            zip.getInputStream(image).use { source ->
                ImageIO.createImageInputStream(source).use { input ->
                    val readers = ImageIO.getImageReaders(input)
                    require(readers.hasNext()) { "Icon is not a raster image" }
                    val reader = readers.next()
                    try {
                        reader.input = input
                        val width = reader.getWidth(0)
                        require(width in 1..512 && reader.getHeight(0) == width) { "Icon must be square and at most 512 pixels" }
                        require(reader.read(0) != null) { "Icon cannot be decoded" }
                    } finally {
                        reader.dispose()
                    }
                }
            }
        }
        manifest
    }

    fun generateKey(privateFile: File, publicFile: File) {
        if (privateFile.exists() || publicFile.exists()) {
            require(privateFile.isFile && publicFile.isFile) { "Incomplete signing pair; restore the matching file from backup" }
            return
        }
        require(privateFile.canonicalFile != publicFile.canonicalFile) { "Key paths must differ" }
        privateFile.parentFile.mkdirs()
        publicFile.parentFile.mkdirs()
        val pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        val attributes = if (privateFile.toPath().fileSystem.supportedFileAttributeViews().contains("posix")) {
            arrayOf(PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))
        } else emptyArray()
        Files.createFile(privateFile.toPath(), *attributes)
        Files.write(privateFile.toPath(), pair.private.encoded, StandardOpenOption.WRITE)
        Files.write(publicFile.toPath(), pair.public.encoded, StandardOpenOption.CREATE_NEW)
    }

    private fun digest(pkg: File) = MessageDigest.getInstance("SHA-256").digest(pkg.readBytes())
    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it.toInt() and 0xff) }

    fun sign(pkg: File, privateFile: File, publicFile: File): Map<String, Any?> {
        require(privateFile.isFile && publicFile.isFile) { "Run mise run generate-key once, then retain and back up that pair" }
        val manifest = validatePackage(pkg)
        val factory = KeyFactory.getInstance("Ed25519")
        val privateKey = factory.generatePrivate(PKCS8EncodedKeySpec(privateFile.readBytes()))
        val publicKey = factory.generatePublic(X509EncodedKeySpec(publicFile.readBytes()))
        val encoded = publicKey.encoded
        require(encoded.size == publicPrefix.size + 32 && encoded.take(publicPrefix.size).toByteArray().contentEquals(publicPrefix)) { "Invalid Ed25519 public key" }
        val digest = digest(pkg)
        val signature = Signature.getInstance("Ed25519").run {
            initSign(privateKey)
            update(digest)
            sign()
        }
        return catalogFields.filter(manifest::containsKey).associateWith(manifest::get).toMutableMap().apply {
            put("package", pkg.name)
            put("sha256", hex(digest))
            put("signature", Base64.getEncoder().encodeToString(signature))
            put("publicKey", Base64.getEncoder().encodeToString(encoded.takeLast(32).toByteArray()))
            put("nsfw", false)
            verify(this, pkg)
        }
    }

    fun verify(entry: Map<String, Any?>, pkg: File) {
        require(entry["package"] == pkg.name) { "Package filename mismatch" }
        val manifest = validatePackage(pkg)
        catalogFields.forEach { require(entry[it] == manifest[it]) { "Catalog/manifest mismatch: $it" } }
        val digest = digest(pkg)
        require(entry["sha256"] == hex(digest)) { "Package digest mismatch" }
        val rawPublic = Base64.getDecoder().decode(entry["publicKey"] as String)
        require(rawPublic.size == 32) { "Invalid raw Ed25519 public key" }
        val publicKey = KeyFactory.getInstance("Ed25519").generatePublic(X509EncodedKeySpec(publicPrefix + rawPublic))
        require(Signature.getInstance("Ed25519").run {
            initVerify(publicKey)
            update(digest)
            verify(Base64.getDecoder().decode(entry["signature"] as String))
        }) { "Signing keys do not match or signature is invalid" }
    }

    fun verifyRepository(directory: File, publisherKey: String, previousIndex: File? = null) {
        val index = readJson(File(directory, "index.json"))
        require(index["formatVersion"] == 1) { "Unsupported repository format" }
        @Suppress("UNCHECKED_CAST")
        val entries = index["plugins"] as List<Map<String, Any?>>
        require(entries.isNotEmpty()) { "Empty repository" }
        listOf("pluginId", "name", "package").forEach { field ->
            val values = entries.map { entry ->
                val value = entry[field] as String
                if (field == "name") value.lowercase().filter(Char::isLetterOrDigit) else value
            }
            require(values.distinct().size == values.size) { "Duplicate $field" }
        }
        val packages = entries.map { entry ->
            val name = entry["package"] as String
            require(name.endsWith(".ppp") && '/' !in name && '\\' !in name) { "Invalid package filename" }
            val pkg = File(directory, name)
            require(pkg.canonicalFile.parentFile == directory.canonicalFile) { "Package escapes repository" }
            require(entry["publicKey"] == publisherKey) { "Unexpected publisher key" }
            verify(entry, pkg)
            name
        }.toSet()
        require(directory.listFiles().orEmpty().filter { it.name.endsWith(".ppp") }.map { it.name }.toSet() == packages) { "Unindexed packages in repository" }
        if (previousIndex != null) {
            val oldIndex = readJson(previousIndex)
            require(oldIndex["formatVersion"] == 1) { "Unsupported previous repository format" }
            @Suppress("UNCHECKED_CAST")
            val previous = oldIndex["plugins"] as List<Map<String, Any?>>
            require(previous.isNotEmpty()) { "Previous catalog is empty; use first-release mode explicitly" }
            val oldIds = previous.map { it["pluginId"] as String }
            require(oldIds.distinct().size == oldIds.size) { "Duplicate published pluginId" }
            previous.forEach { old ->
                require((old["sha256"] as? String)?.matches(Regex("[a-f0-9]{64}")) == true) { "Invalid published package digest" }
                val current = entries.singleOrNull { it["pluginId"] == old["pluginId"] } ?: error("Published provider removed: ${old["pluginId"]}")
                require(current["publicKey"] == old["publicKey"]) { "Published provider changed publisher" }
                val version = (current["versionCode"] as Number).toInt()
                val oldNumber = old["versionCode"] as Number
                val oldVersion = oldNumber.toInt()
                require(oldVersion > 0 && oldNumber.toDouble() == oldVersion.toDouble()) { "Invalid published version" }
                require(version >= oldVersion) { "Published provider version decreased" }
                require(version != oldVersion || current["sha256"] == old["sha256"]) { "Changed package requires a higher versionCode" }
            }
        }
    }

    fun prepareUpgradeTest(pkg: File, destination: File) {
        val manifest = validatePackage(pkg)
        val version = (manifest["versionCode"] as Number).toInt()
        require(version < Int.MAX_VALUE - 1) { "No room for QA upgrade versions" }
        require(!pkg.canonicalFile.toPath().startsWith(destination.canonicalFile.toPath())) { "QA output must not contain its input" }
        if (destination.exists()) check(destination.deleteRecursively()) { "Cannot clear QA output" }
        destination.mkdirs()
        val keys = Files.createTempDirectory("wizestream-upgrade-keys-").toFile()
        try {
            val privateKey = File(keys, "test.pk8")
            val publicKey = File(keys, "test.der")
            generateKey(privateKey, publicKey)
            for ((case, increment) in listOf("baseline" to 0, "upgrade" to 1, "wrong-publisher" to 2)) {
                if (case == "wrong-publisher") {
                    privateKey.delete()
                    publicKey.delete()
                    generateKey(privateKey, publicKey)
                }
                val rewritten = File(keys, "${pkg.nameWithoutExtension.substringBeforeLast('-')}-${version + increment}.ppp")
                val changed = manifest + mapOf("versionCode" to version + increment, "versionName" to "${manifest["versionName"]}-qa.${version + increment}")
                ZipFile(pkg).use { zip ->
                    ZipOutputStream(rewritten.outputStream()).use { output ->
                        for (entry in zip.entries().asSequence()) {
                            output.putNextEntry(ZipEntry(entry.name).apply { time = 0 })
                            if (entry.name == "plugin.json") output.write(JsonOutput.toJson(changed).toByteArray(Charsets.UTF_8))
                            else zip.getInputStream(entry).use { it.copyTo(output) }
                            output.closeEntry()
                        }
                    }
                }
                val signed = sign(rewritten, privateKey, publicKey)
                assemble("DISPOSABLE UPGRADE TEST — $case", listOf(signed to rewritten), File(destination, case))
            }
        } finally {
            check(keys.deleteRecursively()) { "Cannot remove disposable QA signing keys" }
        }
    }

    fun assemble(name: String, artifacts: List<Pair<Map<String, Any?>, File>>, destination: File) {
        require(artifacts.isNotEmpty()) { "No plugins to publish" }
        listOf("pluginId", "name", "package").forEach { field ->
            val values = artifacts.map { (entry, _) ->
                val text = entry[field] as String
                if (field == "name") text.lowercase().filter(Char::isLetterOrDigit) else text
            }
            require(values.distinct().size == values.size) { "Duplicate $field" }
        }
        artifacts.forEach { (entry, pkg) ->
            require(pkg.parentFile.canonicalFile != destination.canonicalFile) { "Staging must not contain build inputs" }
            verify(entry, pkg)
        }
        if (destination.exists()) check(destination.deleteRecursively()) { "Cannot clear repository staging directory" }
        destination.mkdirs()
        artifacts.forEach { (_, pkg) -> pkg.copyTo(File(destination, pkg.name)) }
        writeJson(File(destination, "index.json"), linkedMapOf(
            "formatVersion" to 1, "name" to name,
            "plugins" to artifacts.map { it.first }.sortedBy { it["pluginId"] as String }
        ))
    }
}
