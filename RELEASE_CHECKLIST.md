# Releases and device validation

This file records release safeguards and runtime-validation gaps. User installation instructions are in [`README.md`](README.md); build commands are in [`DEVELOPMENT.md`](DEVELOPMENT.md).

## Latest release

[`v0.2.1`](https://github.com/yshalsager/WizeStream-plugins/releases/tag/v0.2.1) is the current public catalog: 14 plugins, with Alukah excluded. It was published from source commit `95488565ee6bff87ff492d8786050e46aca352cc`. The release includes the signed catalog, every referenced package, checksums, and SDK/source receipts. See the release description for included providers, versions, and requirements.

The first release, [`v0.1.0`](https://github.com/yshalsager/WizeStream-plugins/releases/tag/v0.1.0), was independently downloaded and verified. Its QuranicAudio package hash was `1a19a12af13be074a7af2d2d506cbadcb378b300b4ff0da9af87400455120dfe`. Earlier owner-reported Android testing was of a different package/build and does **not** establish device acceptance of the current catalog. Artwork/content redistribution rights should be reviewed separately from build/signature validation.

## Publishing safeguards

The [`release.yml`](.github/workflows/release.yml) workflow publishes a complete catalog for a new `vX.Y.Z` tag on the default branch. Each changed plugin must have a higher manifest `versionCode`; unchanged plugins retain their published bytes and version. The workflow builds and signs once, then publishes those exact artifacts after signature and continuity verification. It rejects removed providers, publisher changes, downgrades, and changed package bytes under an unchanged version. Never replace a published tag or release to bypass these checks; fix the source/version and publish a new catalog tag.

The existing publisher pair is provisioned in the protected `release-signing` environment. Do not generate or substitute a key for production updates. Keep release tags restricted to trusted maintainers because tagged source runs in the signing workflow. Pull-request checks do not receive publisher secrets. Local build/test commands do not publish.

## Verify a downloaded release

From the downloaded release directory:

```sh
sha256sum --check SHA256SUMS
```

Compare `SOURCE_COMMIT` with the intended tag. To verify the catalog signatures and manifests independently from this checkout:

```sh
mise exec -- gradle verifyRepository -PrepositoryDirectory=/absolute/path/to/downloaded/release
```

For an update, optionally pass the previous catalog with `-PpreviousIndex=/absolute/path/to/previous/index.json`. Keep the release assets together: package URLs in `index.json` are relative to the release directory. Never modify a package after signing.

## Device validation still outstanding

Automated tests establish parsing, packaging, signing and catalog continuity; live checks establish only the tested upstream requests. Neither proves Android playback or compatibility across devices. The earlier owner-reported smoke test was on Android 14/API 34 and WizeStream approximately 1.55; the exact host version and installed package bytes were not recorded. It predates the current 1.56 minimum. No API-24/minified-host acceptance has been recorded.

For future acceptance, use an owned isolated emulator/device with **WizeStream 1.56.0+**, include the exact host APK hash and Android API in the record, and test the signed release artifacts. Do not reset another session's emulator or the owner's app data.

- [ ] Install the catalog and selected plugins; restart and verify plugin identity and icons.
- [ ] For each plugin, test its documented main browse/search flows, pagination, links, and available playback modes.
- [ ] Test seek, background/resume, playlist advancement, and reopening saved history after process death where supported.
- [ ] Verify profile-local preferences/cache and saved items across profiles and restart.
- [ ] In a disposable install, verify same-publisher upgrades preserve state and a wrong-publisher update is rejected.
- [ ] Verify an update to one plugin leaves other installed plugins and saved items intact.

Record the plugin/package digest, host version and APK SHA-256, Android API, checks performed, and outcome. The prior smoke test is the only owner-reported device evidence presently recorded; its details are intentionally not extrapolated to other plugins or current packages.

## Disposable upgrade tests

`mise run prepare-upgrade-test` generates controlled catalogs under `build/qa/upgrade/` for a **fresh isolated emulator only**. They use disposable publishers and must not be installed in the owner's normal app or any installation with the production publisher pinned. Publisher pins are installation-wide, so a separate profile is not sufficient. Regenerating the cases changes the disposable publisher; use a fresh app instance.
