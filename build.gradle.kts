/* SPDX-License-Identifier: GPL-3.0-or-later */
plugins { base }

val repositoryName = providers.gradleProperty("repositoryName")

val generateSigningKey by tasks.registering {
    group = "plugin"
    description = "Create one persistent publisher Ed25519 pair; never replace keys"
    doNotTrackState("Signing keys must never enter Gradle's build cache")
    doLast {
        PluginRepository.generateKey(
            file(providers.gradleProperty("pluginSigningKey").orElse(".keys/signing-key.pk8").get()),
            file(providers.gradleProperty("pluginPublicKey").orElse(".keys/public-key.der").get())
        )
        logger.lifecycle("Signing pair ready. Back it up before publishing; updates must retain this identity.")
    }
}

tasks.named("check") {
    dependsOn(subprojects.map { "${it.path}:check" })
}
tasks.register("verifyRepository") {
    group = "verification"
    description = "Verify staged packages, pinned publisher identity, and optional release continuity"
    doNotTrackState("Verify the exact supplied artifacts without rebuilding them")
    doLast {
        PluginRepository.verifyRepository(
            file(providers.gradleProperty("repositoryDirectory").orElse("build/repo").get()),
            file("publisher-key.pub").readText().trim(),
            providers.gradleProperty("previousIndex").orNull?.let { file(it) }
        )
    }
}
tasks.register("prepareUpgradeTest") {
    group = "verification"
    description = "Prepare disposable same-key upgrade and wrong-publisher packages; never use on an existing install"
    dependsOn(":quranicaudio:pluginPackage")
    doNotTrackState("QA signing keys are disposable and must never enter Gradle's build cache")
    doLast {
        val pkg = project(":quranicaudio").tasks.named<Zip>("pluginPackage").get().archiveFile.get().asFile
        PluginRepository.prepareUpgradeTest(pkg, layout.buildDirectory.dir("qa/upgrade").get().asFile)
        logger.lifecycle("Disposable QA catalogs: build/qa/upgrade/{baseline,upgrade,wrong-publisher}. Fresh emulator app data only.")
    }
}
tasks.register("pluginPackages") {
    group = "plugin"
    dependsOn(subprojects.map { "${it.path}:pluginPackage" })
}
tasks.register("repositoryIndex") {
    group = "plugin"
    description = "Verify signed entries and stage a combined repository"
    dependsOn(subprojects.map { "${it.path}:repositoryEntry" })
    doNotTrackState("The catalog must be verified and staged afresh")
    doLast {
        val artifacts = subprojects.map { provider ->
            val entry = PluginRepository.readJson(provider.layout.buildDirectory.file("plugin/entry.json").get().asFile)
            entry to provider.layout.buildDirectory.file("plugin/${entry["package"]}").get().asFile
        }
        PluginRepository.assemble(repositoryName.get(), artifacts, layout.buildDirectory.dir("repo").get().asFile)
        logger.lifecycle("Wrote ${artifacts.size} signed plugins and index.json to build/repo")
    }
}
