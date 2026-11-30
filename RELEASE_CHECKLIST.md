# Automated releases and device coverage

## Current evidence

- **First automated private release: passed.** [v0.1.0](https://github.com/yshalsager/WizeStream-plugins/releases/tag/v0.1.0) was built, signed, and published as Latest by [release run 46427462601](https://github.com/yshalsager/WizeStream-plugins/actions/runs/46427462601), from source `6c7efa13c8a0b0abb8d9aa13802ed78f9fc4e0aa`. Both jobs passed without annotations. All six release assets were downloaded afterward; checksums, source/SDK receipts, the original publisher pin, and the Ed25519 signature were independently verified. The package matches the local candidate's exact bytes and SHA-256 `1a19a12af13be074a7af2d2d506cbadcb378b300b4ff0da9af87400455120dfe`. The owner subsequently made the repository public; the stable catalog URL and referenced package were verified to download without authentication, with the same released package hash. Artwork redistribution permission remains unreviewed.
- With explicit owner approval, the existing signing pair was provisioned into the `release-signing` environment. Allowed deployment refs are the `master` branch and `v*` tags. No key was regenerated or printed. This environment setup is complete; the one-time instructions below remain for reference.
- **Previous owner-confirmed phone smoke test: passed.** The owner confirmed the QuranicAudio build after the five-feed, partial-playlist, and playback-metadata fixes, before the minimum-host change. The reported environment is **Android 14/API 34**, with WizeStream recalled as **approximately 1.55**, not confirmed. This is reported device evidence, not acceptance of the rebuilt candidate.
- Previously supplied private package: `quranicaudio-1.ppp`, version `1 / 0.1.0`, SHA-256 `3a77ac8a77ea4021e5fe426ac26b91658f06394d737a7a701d2299ce975abeb5`. This is the local artifact hash; installed bytes were not independently read back from the phone.
- The host APK hash, minification status, profile isolation, saved-state restoration, and signed-update behavior were not separately reported. They remain unverified.
- SDK generation and the declared minimum host remain **WizeStream 1.56.0** (`minHostVersionCode: 1056000`). Native API `2.0`, Android API `24`, private plugin version `1 / 0.1.0`, and publisher identity are unchanged. The earlier approximately-1.55 test does not establish acceptance of the new minimum-host manifest.
- Rebuilt candidate: `build/repo/quranicaudio-1.ppp`, SHA-256 `1a19a12af13be074a7af2d2d506cbadcb378b300b4ff0da9af87400455120dfe`. Its signature and publisher were verified independently; only `plugin.json` differs inside the archive. Device acceptance is **unverified**. The previous package and matching catalog are preserved under `build/acceptance/3a77ac8a77ea4021e5fe426ac26b91658f06394d737a7a701d2299ce975abeb5/`.
- The owner chose to retain the current setup rather than add an API-24 emulator workflow. No physical phone or another session's emulator was accessed. Automated releases do not claim these missing runtime checks passed.

## Faqieh implementation (not released)

- A separate `:faqieh` provider, version `1 / 0.1.0` (owner-requested unpublished version reset; features retained), implements the owner-approved stock-host compromise: cached FAQieh audio with FAQieh SRT tracks, the Arabic **صوتي** suffix for uncached audio handoff, a **Play video** Related-item shortcut, and native YouTube playback with its manual Listen/Video switch. Video does not silently substitute cached audio when unavailable. The ten recording feeds are Audio, Video, Tafsir, Hadith, Fiqh, Seerah, Aqeedah, Usul al-Fiqh, Arabic and Tazkiyah; topics are documented Arabic keyword searches, not official API categories. Browseable Speakers/Channels/Playlists directories use native channel tabs with typed, server-paginated entity lists. Related-item links and public collection-root URL handlers expose the directories; following one makes it available to the host's Channel home-tab chooser, without putting non-recording items into a recording kiosk.
- A draft that copied YouTube sources under FAQieh ownership was removed after review found it lost the host's YouTube-specific transport. The owner chose handoff instead of a host change. Do not claim automatic Listen selection, FAQieh transcripts on handed-off videos, live-position transfer, or seamless two-way source switching. No host/SDK source was modified.
- **Acceptance requirement:** leave **Auto-enqueue next stream** off (the host default) while using the Related-item Play video shortcut. Related cards cannot be marked manual-only by this SDK; enabling auto-enqueue can automatically replay the same recording via its YouTube URL. Verify manual shortcut selection, disabled auto-enqueue, and return navigation on Android; merely moving the card lower does not remove it from autoplay candidates.
- The owner requested resetting the unpublished FAQieh source version to `1 / 0.1.0`, pushing without release, and starting Tilawat Al Haramain. Historical test versions 1–4 and their signed bundles remain preserved; the reset is not an upgrade path for those installed test builds. No phone changes or replacement publisher identity were made.
- No new release tag or signed catalog has been published. The public `v0.1.0` catalog still contains only QuranicAudio. Building both modules reproduces QuranicAudio's published package SHA-256 `1a19a12af13be074a7af2d2d506cbadcb378b300b4ff0da9af87400455120dfe`.
- The owner reported version `3 / 0.1.2` as working ("all works"), then requested the **صوتي** label used in version 4. This is owner-reported acceptance of the test bundle, not independently observed device testing. Exact host/Android versions and individual playback/CC, pinning, restoration and signed-update checks were not separately recorded. Artwork redistribution permission remains unreviewed. The native 1.56 Listen/visualizer, background and car presentations disable subtitles; plugin SRT exposure does not fix those host modes. Bounded Mofied sessions are out of scope for this first implementation; do not claim native Mofied session playback or seamless cached-audio/YouTube-video switching.

## One-time GitHub setup (owner action)

1. CI exports the SDK from pristine upstream **WizeStream v1.56.0**, commit **`f219fa1880997de913b534dd59ba39a07d4c56e2`**, pinned in `SDK_COMMIT`, and caches only the JAR. `SDK.sha256` is checked on cache hits and fresh builds. No SDK hosting or URL variable is required. Normal plugin development remains standalone; changing the SDK pin requires a reviewed clean export and checksum update.
2. Enable **Check plugins** and **Release plugins**. PR jobs have read-only repository access and no publisher secrets. Ordinary CI runs exporter/publisher guard tests, offline provider/build-logic checks, native packaging/signing integration, unsigned builds, and disposable upgrade-package generation. Actions are pinned by commit.
3. Protect the default branch and restrict creation/movement of **`v*` release tags** to trusted maintainers. Tagged code executes during signing. Create the **`release-signing`** environment and allow the default branch (for manual dispatch) and **`v*` tags** (for automatic releases) in its deployment branch/tag rules. Required reviewers can add an approval pause; once allowed to run, the workflow signs and publishes automatically without manual promotion.
4. The owner must securely provision the **existing** pair as environment secrets **`PLUGIN_SIGNING_KEY_BASE64`** (Base64 of PKCS#8 DER) and **`PLUGIN_PUBLIC_KEY_BASE64`** (Base64 of X.509 DER). Never paste private bytes into chat, logs, source, or a PR. Do not generate a replacement key. The public raw key must match `publisher-key.pub`. Publisher secrets are used only in the signing step; temporary key files have restrictive permissions and are removed afterward.
5. The publishing job requests `contents: write`; the build/signing job remains read-only. Repository/organization Actions policies must permit that job-level permission. The publishing job receives the signed artifact by immutable artifact ID, not the signing secrets.
6. Repository visibility is unchanged. A release in a private repository stays private; unauthenticated WizeStream catalog access requires a public repository. Review website-artwork redistribution permission and corresponding-source obligations before changing visibility or distributing publicly.

No production secrets are provisioned, release tags created, or releases published by the local check/build commands.

## Release automatically

Commit and push the intended source to the default branch. Each changed provider must have a higher manifest `versionCode`; unchanged providers retain their exact package bytes and version. Then push a new **`vX.Y.Z` catalog tag**:

```sh
git tag -a v0.1.1 -m 'Update plugin catalog'
git push origin v0.1.1
```

The tag labels the complete catalog, not a synchronized version for all providers. No separate first-release flag or manual artifact upload/promotion is needed. **Run workflow** on the default branch can also build and automatically publish an existing tag.

The workflow:

1. Validates the tag and checks its commit is on the trusted default branch.
2. Runs offline/native packaging checks, builds all included providers, signs with the existing publisher identity, and verifies the complete catalog.
3. Preserves `index.json`, every referenced `.ppp`, `SOURCE_COMMIT`, `SDK_COMMIT`, `SDK.sha256`, and `SHA256SUMS` as an immutable Actions artifact.
4. Downloads those exact files in a separate publishing job, without rebuilding or re-signing. It automatically finds the previous published catalog and rejects removed providers, publisher changes, version downgrades, and changed bytes at unchanged versions. A failed API call/download stops publication instead of being treated as a first release.
5. Verifies checksums and that the tag still points to the built commit. GitHub CLI uploads all assets into a temporary draft and publishes it as **Latest** only after every upload succeeds. Existing published releases are rejected, never clobbered. Failed uploads do not publish an incomplete catalog; the CLI attempts to clean up the draft it created.

Signing secrets must be configured before triggering a release. Missing or mismatched keys fail the workflow; no replacement production identity is generated. If a run fails, inspect its error and any leftover draft before retrying. Never delete or replace a published release's assets to bypass continuity checks; fix the provider version and use a new catalog tag.

The publicly accessible stable catalog URL is:

```text
https://github.com/yshalsager/WizeStream-plugins/releases/latest/download/index.json
```

## Verify downloaded release bytes

From a downloaded release directory, run `sha256sum --check SHA256SUMS` and compare `SOURCE_COMMIT` with the intended tag. To verify the signatures and manifests independently, run from this source repository **without rebuilding**:

```sh
mise exec -- gradle verifyRepository -PrepositoryDirectory=/absolute/path/to/downloaded/release
# For an update, also supply the previous published catalog:
mise exec -- gradle verifyRepository -PrepositoryDirectory=/absolute/path/to/downloaded/release -PpreviousIndex=/absolute/path/to/previous/index.json
```

Retain the downloaded `SHA256SUMS` as the artifact receipt. Do not modify archives after signing.

## Optional controlled upgrade packages (fresh emulator only)

```sh
ANDROID_HOME=/absolute/path/to/android-sdk mise run prepare-upgrade-test
```

Outputs are under `build/qa/upgrade/`:

| Catalog | Purpose |
| --- | --- |
| `baseline/index.json` | Current provider version with a disposable test publisher |
| `upgrade/index.json` | Same ID and test publisher, higher version |
| `wrong-publisher/index.json` | Same ID, another higher version, a different test publisher |

These are **not release artifacts**. They retain the compiled provider DEX but rewrite the manifest's QA version/name and use disposable keys. No production key, source manifest, or `build/repo` package is changed. Private QA keys are deleted after generation. Regenerating changes the disposable publisher; restart the test in a fresh emulator app instance rather than reusing an earlier publisher pin.

Never install these into the owner's normal app or a profile that has the production publisher pinned. A separate profile alone is not sufficient: publisher pins are installation-wide.

## Device coverage record

The following are follow-up checks, **not automated release gates or claims of successful testing**. For minimum-version coverage, use Android API 24 and a minified **WizeStream 1.56.0** host. Record the exact host version, APK SHA-256, Android API, plugin digest, and result. Use an owned isolated emulator with `ANDROID_SERIAL` set explicitly; never reset another device or the owner's app data.

- [ ] Install the exact signed artifact and matching catalog; restart and check identity and website icon.
- [ ] Open all five feeds, search/filter, paginate, open reciters and full/partial playlists, and follow public/direct/synthetic links.
- [ ] Play, seek, background/resume, advance playlists, and reopen after process death. Playback must not wait for reciter metadata.
- [ ] Verify profile-local cache/preferences and saved content remain isolated and survive switching profiles and restarting.
- [ ] Reopen saved history and playlist entries and verify provider identity, names, and URLs.
- [ ] In a fresh test instance, verify disposable same-key upgrades preserve content/settings and wrong-publisher upgrades are rejected without losing state.
- [ ] Before production updates, separately verify a properly versioned production-identity update in an isolated instance; disposable-key tests do not prove that update path.
- [ ] Once two real providers exist, verify updating one leaves the other installed and unchanged. The multi-module build fixture proves packaging isolation, not installed runtime behavior.

| Candidate/QA case | Plugin SHA-256 | Host version / APK SHA-256 | Android API | Checks and result |
| --- | --- | --- | --- | --- |
| Previous owner phone smoke | `3a77ac8a77ea4021e5fe426ac26b91658f06394d737a7a701d2299ce975abeb5` | Approximately 1.55 (owner recollection); APK hash not recorded | 34 / Android 14 | Owner reports smoke test passed; local artifact hash shown, installed bytes not read back; other checks not inferred |
| Rebuilt 1.56.0+ candidate | `1a19a12af13be074a7af2d2d506cbadcb378b300b4ff0da9af87400455120dfe` | Not tested | Not tested | Signature/metadata verified locally; device acceptance unverified |
