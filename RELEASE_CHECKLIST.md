# Release acceptance

## Current evidence

- **Previous owner-confirmed phone smoke test: passed.** The owner confirmed the QuranicAudio build after the five-feed, partial-playlist, and playback-metadata fixes, before the minimum-host change. This is reported device evidence, not acceptance of the rebuilt candidate.
- Previously supplied private package: `quranicaudio-1.ppp`, version `1 / 0.1.0`, SHA-256 `3a77ac8a77ea4021e5fe426ac26b91658f06394d737a7a701d2299ce975abeb5`. This is the local artifact hash; installed bytes were not independently read back from the phone.
- The phone's Android API level, host APK hash, minification status, profile isolation, saved-state restoration, and signed-update behavior were not separately reported. They remain open gates.
- SDK generation and the declared minimum host are now **WizeStream 1.56.0** (`minHostVersionCode: 1056000`). Native API `2.0`, Android API `24`, private plugin version `1 / 0.1.0`, and publisher identity are unchanged. Raising the manifest minimum changes the package digest; the new candidate needs its own device receipt.
- Rebuilt candidate: `build/repo/quranicaudio-1.ppp`, SHA-256 `1a19a12af13be074a7af2d2d506cbadcb378b300b4ff0da9af87400455120dfe`. Its signature and publisher were verified independently; only `plugin.json` differs inside the archive. Device acceptance is **pending**. The previous package and matching catalog are preserved under `build/acceptance/3a77ac8a77ea4021e5fe426ac26b91658f06394d737a7a701d2299ce975abeb5/`.
- The shared emulator host `spare` could not be resolved when preparing this gate. No physical phone or another session's emulator was accessed.

## Reproducible CI setup (owner action)

1. No SDK URL variable or SDK hosting is required. CI exports the SDK from pristine upstream **WizeStream v1.56.0**, commit **`f219fa1880997de913b534dd59ba39a07d4c56e2`**, pinned in `SDK_COMMIT`, and caches the exported JAR. `SDK.sha256` is checked on both cache hits and fresh builds. Export requires the exact clean source and refuses source mutation or mismatched SDK bytes; no automatic checksum update occurs. Normal plugin development still consumes a standalone JAR without app source. Changing the SDK pin requires a reviewed clean export and updated checksum, not a mutable latest tag.
2. Enable the **Check plugins** workflow. PR jobs have read-only repository access, no publisher secrets, and no live-site dependency. They run offline checks, two-module native packaging/signing integration, unsigned builds, and disposable update-package generation. Actions are pinned by commit.
3. Create the **`release-signing`** GitHub environment with required reviewers and restrict it to the trusted default branch. Require review of the source tag as well: tagged code is executed during the signing build. Do this **before** storing any signing secrets; an unprotected environment is not an approval gate.
4. The owner must securely provision the existing pair as environment secrets **`PLUGIN_SIGNING_KEY_BASE64`** (PKCS#8 DER) and **`PLUGIN_PUBLIC_KEY_BASE64`** (X.509 DER). Never paste private bytes into chat, logs, source, or a PR. Do not generate a replacement production key. The public raw key must match `publisher-key.pub`.
5. Protect the default branch and release tags. The **Prepare signed release candidate** workflow is manual, runs only from the default branch, and checks out the specified existing source tag. Tags must use letters, numbers, `.`, `_`, or `-`. It **only stages an Actions artifact**; it has no publishing permission or public-release step.
6. For the first public release only, explicitly select `first_release`; the workflow refuses this mode if a non-draft public release already exists. Later candidates download the latest published `index.json` and reject removed providers, publisher changes, version downgrades, and different package bytes under an existing version. Network/download failures stop the job, not bypass the comparison.

The candidate contains `index.json`, every referenced `.ppp`, `SOURCE_COMMIT`, `SDK_COMMIT`, the SDK checksum, and `SHA256SUMS`. Download it before device acceptance. Do not rebuild or re-sign after testing.

## Controlled upgrade packages (fresh emulator only)

```sh
ANDROID_HOME=/absolute/path/to/android-sdk mise run prepare-upgrade-test
```

Outputs are under `build/qa/upgrade/`:

| Catalog | Purpose |
| --- | --- |
| `baseline/index.json` | Current provider version with a disposable test publisher |
| `upgrade/index.json` | Same ID and test publisher, higher version |
| `wrong-publisher/index.json` | Same ID, another higher version, a different test publisher |

These are **not release candidates**. They retain the compiled provider DEX but rewrite the manifest's QA version/name and use disposable keys. No production key, source manifest, or `build/repo` package is changed. Private QA keys are deleted after generation. Regenerating replaces the QA catalogs and changes their disposable publisher; restart the test on a fresh emulator app instance rather than trying to reuse an earlier publisher pin.

Never install them into the owner's normal app or a profile that has the production publisher pinned. Use a new emulator/app instance for this test. A separate profile alone is not sufficient: publisher pins are installation-wide.

## Required device gates

Run on **Android API 24** and a **minified release host**, including the declared minimum **WizeStream 1.56.0**, recording the exact host version, APK SHA-256, Android API, plugin digest, and test result. Testing only the latest host does not prove compatibility with the declared minimum. Use an owned isolated emulator; set `ANDROID_SERIAL` explicitly. Never reset another device or the owner's app data.

- [ ] Install the exact signed release candidate with its matching catalog. Restart and verify identity and website icon.
- [ ] Open all five feeds, search/filter, paginate, open reciters and full/partial playlists, and follow public/direct/synthetic links.
- [ ] Play, seek, background/resume, advance playlists, and reopen after process death. Check that playback does not wait for reciter metadata.
- [ ] In profile A, browse to populate its catalog cache and save a track/playlist. Switch to a fresh profile B: no saved content or profile-local preferences may leak. Switch back: A's state must remain.
- [ ] Restart the app and reopen saved history and playlist entries. Verify names, provider identity, and URLs still resolve.
- [ ] In a separate fresh test instance, install the **disposable baseline** and save content/settings in profile A. Install the **same-key upgrade**, restart, and confirm the version increases while saved content, provider identity, and profile state survive.
- [ ] Attempt the **wrong-publisher upgrade**. The host must reject it, retain the previous working version, and preserve saved state.
- [ ] Repeat the signed-update check with production identity before public updates, using an isolated instance and a properly versioned production candidate. Disposable-key tests do not prove an upgrade of the owner's existing installation.
- [ ] Once a second real provider exists, verify that updating one leaves the other installed and unchanged. The current two-module build fixture proves packaging isolation, not two installed provider runtimes.
- [ ] Review website-artwork redistribution permission and corresponding-source obligations before public distribution.

Record receipts below, or attach them to the release issue. Do not tick a gate from JVM or debug-host evidence alone.

| Candidate/QA case | Plugin SHA-256 | Host version / APK SHA-256 | Android API | Checks and result |
| --- | --- | --- | --- | --- |
| Previous owner phone smoke | `3a77ac8a77ea4021e5fe426ac26b91658f06394d737a7a701d2299ce975abeb5` | Not recorded | Not recorded | Owner reports smoke test passed; local artifact hash shown, installed bytes not read back; other gates not inferred |
| Rebuilt 1.56.0+ candidate | `1a19a12af13be074a7af2d2d506cbadcb378b300b4ff0da9af87400455120dfe` | Pending | Pending | Signature/metadata verified locally; device acceptance pending |

## Promotion (manual, only after acceptance)

From the downloaded candidate directory, verify `sha256sum --check SHA256SUMS`. Check `SOURCE_COMMIT` against the intended source tag. In this repository, run the verifier **without rebuilding**:

```sh
mise exec -- gradle verifyRepository -PrepositoryDirectory=/absolute/path/to/downloaded/candidate
# For an update, also supply the previous public catalog:
mise exec -- gradle verifyRepository -PrepositoryDirectory=/absolute/path/to/downloaded/candidate -PpreviousIndex=/absolute/path/to/previous/index.json
```

Retain `SHA256SUMS` as the acceptance receipt. Only after all applicable boxes pass, the owner can create a **draft** GitHub release from the source tag and attach the exact tested files:

```sh
# Run from the downloaded candidate directory; substitute your real tag and repository.
gh release create YOUR_SOURCE_TAG --repo yshalsager/WizeStream-plugins --verify-tag --draft --title YOUR_SOURCE_TAG --notes-file /absolute/path/to/release-notes.md index.json ./*.ppp SHA256SUMS SOURCE_COMMIT SDK.sha256 SDK_COMMIT
```

Confirm all providers and relative package links are present, then publish the draft explicitly. Do not clobber an existing release's assets, overwrite a published plugin version, or rebuild during promotion. Preserve the permanent publisher identity. No release or SDK upload, secret provisioning, tag creation, or workflow dispatch is performed by the local preparation commands.
