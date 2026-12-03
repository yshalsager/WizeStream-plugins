# Shawared · شوارد

Independent native audio provider, source version **1 / 0.1.0** (Arabic content labels; earlier reset/test builds preserved), for WizeStream **1.56.0+**, Android **API 24+**. Implemented and locally checked; **unpublished**. The owner reports the earlier signed v1 working perfectly; host/Android versions and individually enumerated checks were not recorded. The current candidate's new feed picker entries and concurrent-cache fix have not been device-retested.

## Features

- **36 main feeds** in the host's home-feed picker: the unchanged **Recent** feed, **22 Arabic theme feeds** (الحكمة، الزهد، الغزل، الرثاء، المديح النبوي، …), and **13 reciter feeds** labelled **إلقاء — [name]**. Each contains playable recording cards, in Shawared's catalog order (newest library additions first, not recording dates). Recent already contains all recordings; there is no duplicate All feed.
- To add them, open WizeStream's home-tab settings, add a feed/kiosk tab, select **Shawared**, then choose the theme or reciter. Installing the plugin does not automatically add 36 tabs.
- Theme membership uses the catalog's **primary subject**, not secondary themes from individual poem bundles. Picker labels/IDs are bundled to keep discovery offline; new upstream themes/reciters require a plugin update, while the actual recording lists refresh from the live catalog.
- **Audio / Reciters / Poets** search using Arabic/English titles, person names, and opening verses. Search folds Arabic vowel marks/tatweel and common letter variants. It does not search the full poem text.
- Pinnable **reciter and poet directories**: select **تصفح الملقين / تصفح الشعراء** from Related items, or the first result in the corresponding people search. Follow the directory and pin it as a **Channel** home tab. Keep the host's Channels tab enabled for directories and Tracks tab enabled for people. Recording-only home feeds cannot hold people cards.
- Person channels with Tracks tabs and biographies fetched on opening the person page, not per card.
- Direct M4A audio, multiple recordings per poem, exact published audio keys, upstream durations, related recordings and poem text in the description.
- **Arabic timestamped transcripts**: open **Transcript** in the host's description/details section. Generated inline SRT follows the selected recording's half-verse timings. The host transcript UI supports reading, search, copy and tap-to-seek. No hosted SRT, fake video, host change or separate API key is needed.

The transcript is **not** automatically highlighted text over the audio player. Stock Listen/background/car modes do not render caption overlays. Transcript UI behavior is verified from the pinned host source, with SDK metadata/serialization tests; actual on-device rendering and seeking remain unverified.

## URLs and data

Content is fetched from `https://shawared.com/content/v1/`; audio is fetched from `https://audio.shawared.com/`. No HTML parsing or GitHub runtime dependency.

- `/poems/{id}` selects the first published recording.
- `/reciters`, `/poets`, `/reciters/{id}`, `/poets/{id}` open directories/people.
- `/en/` aliases are accepted; metadata/transcripts currently use Arabic.
- `?b={verse}` seeks to that verse's earliest valid timing. Missing timings give an unavailable error rather than jumping to the wrong verse. The extractor timestamp API uses whole seconds, so verse-link seeking rounds down; transcript timestamps preserve milliseconds.
- `?recording={id}` is a **plugin-owned selector**, not an asserted Shawared website feature. Resolved stream URLs and IDs retain it, including when a bare poem link first resolves; the host saves that canonical recording URL so later recording-order changes do not switch saved items.
- Unknown/removed recording IDs are not replaced with a different recording. No direct audio filename is synthesized if metadata is missing.

JSON responses use the host's streaming downloader with a 4 MiB byte limit and are closed on success or failure. No private HTTP client is used.

Catalog cache: profile-bound, persisted, one-hour freshness, ETag revalidation for an in-memory expired catalog, refetch after expired/corrupt saved state. Poem/person bundles share a service-local 16-entry LRU cache, invalidated on catalog changes. Bundle downloads run outside the cache lock, so a slow biography cannot block other browsing or playback. Responses that arrive after a catalog change are not put back into the invalidated cache. Refresh failures surface as errors and can be retried; they do not erase the last saved valid catalog.

Local result pages contain up to 24 items. Continuations include the owner and catalog fingerprint; they survive serialization but reject a changed catalog with a request to reopen the list, instead of silently skipping/duplicating recordings.

Malformed/missing timeline entries are omitted, not converted to fabricated cues. Repeated verses at different times are retained. Empty timelines expose no transcript but remain playable.

## Validation

```sh
mise run test -- shawared
mise run test-live -- shawared
ANDROID_HOME=/path/to/android-sdk mise run build -- shawared
```

Offline fixtures are synthetic. Tests cover URL boundaries, catalog/bundle validation, Arabic search, typed directories/channels, pagination restoration and changed-catalog rejection, multiple/missing recordings, direct audio, verse links, inline SRT and SDK `StreamInfo` serialization, canonical saved-recording identity across recording-order changes, bounded streaming/response closure, cache/profile isolation, ETag refresh, LRU eviction, concurrent playback during a pending biography, refresh/in-flight response races, and retryable failures.

The opt-in live test checks all 36 feeds and their complete pagination against the real catalog, loads the `a-ankarta-daran` poem and its reciter, then requests only 64 audio bytes. It checks upstream metadata and HTTP range behavior, **not Android media decoding or transcript UI**.

Earlier signed logo update: `build/testing/shawared-v4/index.json`, with `shawared-4.ppp` alongside it. Restart WizeStream after updating. Version 3 remains in the unchanged combined catalog at `build/testing/arabic-entries/index.json`. Arabic feed/filter labels retain old feed IDs and URLs; cached custom host-tab titles may need renaming. Earlier signed test bundles remain preserved in `build/testing/shawared-v1/` and `build/testing/shawared-v2/`.

The earlier source reset was not an in-place upgrade for test versions 1 or 2. Version 4 updates all previous test versions, uses the same publisher, and retains their saved identities. No downgrade, uninstall or device changes were performed. The plugin ID, publisher identity and saved URLs are unchanged. Ordinary build tasks do not sign, publish, install, or modify host code.

## Rights and release gate

See [`src/main/resources/SHAWARED_NOTICE.txt`](src/main/resources/SHAWARED_NOTICE.txt), which is included in the package.

- Provider code: AGPL-3.0-only. No upstream PolyForm-licensed application implementation was copied.
- Shawared's edited text/timings and derived transcript: CC BY-NC-SA 4.0, with source, attribution, license and conversion notice in the description/package. No upstream content corpus is bundled.
- Recordings belong to their reciters; the repository licenses do not grant audio rights. No recordings are bundled or mirrored.
- The icon uses [Shawared's official mark](artwork/README.md) adapted for host tinting. Review branding permissions before public redistribution.

**Before any public catalog release:** clarify permission for audio integration, review noncommercial/share-alike obligations and naming, and device-test the exact signed candidate. Adding this module includes it in automatic combined-catalog builds; do not tag a release before these checks. Existing published provider manifests and shared packaged license files are left unchanged to preserve their bytes.
