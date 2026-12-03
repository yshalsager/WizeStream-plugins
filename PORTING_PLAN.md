# Grayjay → WizeStream porting plan

## Decision

Use **one Kotlin/JVM Gradle multi-project repository**, with **one independently installable WizeStream plugin per provider** and **one combined signed repository index**. Use **mise for pinned Java/Gradle versions and developer tasks**, with an exported SDK JAR. Normal development remains standalone and requires no app source checkout.

Port the provider behavior, not the Grayjay runtime. Do not embed a JavaScript engine, copy generated Grayjay bundles, or make one giant service containing all providers.

**First-slice status:** mise tooling, shared packaging/signing/catalog logic, the native QuranicAudio provider, offline tests, and an opt-in live check are implemented. See `README.md` for executable commands. The owner confirmed the five-feed, actual file-list playlist, and cache-only playback-metadata build on Android 14/API 34, recalling WizeStream approximately 1.55, before the manifest minimum was raised to 1.56.0. CI workflows (including cached SDK export from upstream v1.56.0 at `f219fa1880997de913b534dd59ba39a07d4c56e2`), tag-triggered automatic catalog publishing, pinned SDK/publisher checks, and disposable upgrade catalogs are implemented. The owner declined an additional emulator workflow; API-24/minified-1.56.0, update, and profile behavior remain unverified. With explicit owner approval, the existing publisher pair is now configured in the ref-restricted signing environment, and the first private catalog `v0.1.0` was published successfully by the automated workflow. The owner subsequently made the repository public; unauthenticated catalog/package downloads are verified, while artwork redistribution permission remains unreviewed. See `RELEASE_CHECKLIST.md`.

**Second-provider status:** the owner selected Faqieh next and chose a stock-host compromise rather than modifying WizeStream: cached FAQieh audio/SRT, native YouTube handoff with manual Listen/Video selection, clearly labelled uncached recordings and a Play video shortcut. `:faqieh` implements ten recording feeds (Audio, Video and eight topic keyword searches), seven search modes, speaker/channel tabs, server-paginated playlists and timestamped transcript search. Speakers/Channels/Playlists also have paginated browse directories, represented explicitly as native channel-style pages. Follow a directory to add it through the host's Channel home-tab chooser; recording kiosks never receive non-stream cards. YouTube handoff uses YouTube identity/captions; it cannot retain FAQieh transcripts or auto-select Listen. Fixture and opt-in live API/media checks pass, and native packaging leaves QuranicAudio's published SHA-256 unchanged. The owner reports the version-3 test bundle working; exact device/version details and individual restoration/update checks remain unrecorded. Faqieh remains unpublished; bounded Mofied sessions and artwork permission review are not completed.

**Third-provider status:** `:tilawatalharamain` implements four real mosque home feeds, hierarchical browse channels, actual direct-category playlists, server public-form recording search, collection-index search, official MP3 metadata and native YouTube handoff. Its normal HTML categories are directories, not Inertia or flattened recording feeds. A provider-private fixed-origin HTTPS client enforces real chain trust plus exact-apex SAN identity during authentication, honors the installed default proxy/authenticator, rejects redirects, and isolates anonymous mosque sessions. JVM fixture/TLS/proxy tests, production-transport live checks and disposable three-provider-plus-fixture native integration pass; Android/API-24 and YouTube playback are not device-verified. It remains unpublished; see `plugins/tilawatalharamain/README.md` and `VALIDATION.md` for limits and provenance. QuranicAudio and FAQieh implementation/package inputs remain unchanged.

## Inspection baseline

| Repository | Inspected revision | Findings |
| --- | --- | --- |
| `../WizeStream-Plugin-Template` | `9e9556c6ca9c53de2907bcb3c21fdb4dd2d880bc` | Standalone native API 2.0 Kotlin skeleton; packaging, D8, Ed25519 signing, and a single-plugin catalog are implemented. Website extraction is not. |
| `../grayjay-plugins` | `ffd532d0764c278ee9180b3a42db4e9db6124971` | 25 registered providers; roughly 18,000 lines of provider JavaScript; shared HTTP/text/media/paging utilities; provider live tests. |
| `../WizeStream` | `487ab6a2dbf4aaa4c795e1f09daedc6d28d14ffb` | Available host source, SDK exporter, plugin contract, and playback implementation. Some host features are explicitly unreleased. |
| This repository | No commits/files before this plan | No existing build or application code to preserve. |

Important inspected paths:

- Template: `build.gradle.kts`, `gradle.properties`, `src/main/resources/plugin.json`, and `src/main/kotlin/org/example/wizestream/demo/{ExamplePlugin,ExampleService}.kt`.
- Grayjay: `plugins/registry.json`, `src/plugins/*`, `src/lib/*`, provider configs, and `tests/live/*`.
- Host: `docs/plugins.md`, `app/build.gradle.kts` (`pluginSdkJar`), extractor interfaces, `extractor/plugin/PluginSetting.java`, and `player/resolver/PluginPlaybackSources.kt`.

## 1. Repository layout

```text
mise.toml
mise.lock                         # resolved Java/Gradle versions and checksums
settings.gradle.kts
build.gradle.kts                  # aggregate validation/catalog tasks
gradle.properties                 # host-compatible dependency/compiler pins
buildSrc/
  build.gradle.kts
  src/main/kotlin/
    wizestream-plugin.gradle.kts  # shared plugin build convention
shared/src/main/kotlin/           # add only after a second provider needs it
plugins/
  quranicaudio/
    build.gradle.kts              # applies the convention
    src/main/kotlin/io/github/yshalsager/wizestream/quranicaudio/
    src/main/resources/plugin.json
    src/main/resources/icon.png   # bundled monochrome/transparent service icon
    src/test/kotlin/
    src/test/resources/fixtures/
  mp3quran/
  ...                            # other providers, added as implemented
build/repo/                      # generated, ignored
  index.json
  quranicaudio-1.ppp
  mp3quran-1.ppp
.sdk/wizestream-plugin-api.jar   # ignored optional local SDK artifact
.keys/                           # ignored publisher signing pair; backed up externally
LICENSES/
PORTING_PLAN.md
README.md
.github/workflows/
```

- Include only implemented provider modules in Gradle settings; do not create 25 published placeholder services.
- Each module owns its manifest, entry class, service/extractors, tests, and independent version. The manifest is the authority for name, ID, version, and requirements; do not duplicate them in a second registry.
- Use permanent IDs such as `io.github.yshalsager.wizestream.quranicaudio`. Convert hyphens in provider slugs to underscores in IDs/packages (`saleh_af`, `alquran_cloud`, `islamweb_audio`); preserve original slugs for directories and tasks.
- The public no-argument entry implements `WizeStreamPlugin`; pass the host-assigned `serviceId` unchanged to `StreamingService`. Service name must match the manifest.
- Compile genuinely shared Kotlin source into each plugin's own JAR/DEX. Do not introduce a separately installed common plugin or assume Gradle project dependencies are automatically included by the template's `jar` task.
- Start with provider-local code. Extract small shared text, paging, HTTP, Quran, or item helpers only when actually reused. No universal provider framework.

## 2. Build and packaging changes

Adapt the template once into a Gradle convention plugin instead of copying its approximately 300-line build script into every module.

Preserve its compatibility and security behavior:

- JDK 21, Gradle **9.5.1** (managed by mise), and Kotlin **2.3.21**.
- Android platform **`android-37.0`** for packaging. Build Tools **36.1.0** belong to the optional host SDK-export build, not ordinary plugin builds.
- D8 compiler minimum **23** and `desugar_jdk_libs_configuration_nio` **2.1.5**; manifest installation minimum **24**. These are different requirements. First-slice packaging uses pinned build-only D8 **9.2.41**, because Build Tools 36.1.0's bundled D8 reports Kotlin 2.3 metadata errors.
- SDK, Kotlin stdlib, nanojson, jsoup, commons-lang3, and annotations remain host-provided `compileOnly` dependencies, using the template's versions. JVM tests need the SDK and the libraries they execute on their test runtime classpath.
- Deterministic archive ordering/timestamps, required manifest/DEX checks, icon checks, forbidden host-class namespace checks, and signature self-verification.
- Ed25519 signs the raw 32-byte SHA-256 digest, not its hexadecimal text. Catalog public keys are raw 32-byte Base64 values, not DER files.

Multi-project adjustments:

1. Resolve SDK and signing paths against `rootProject`, not each module directory. Support external SDK/key paths through Gradle properties.
2. Name packages using **`project.name`**, not the template's `rootProject.name`, so modules cannot overwrite one another.
3. Keep `:<provider>:pluginPackage` as the unsigned archive task. Replace the template's single-plugin `repositoryIndex` with `:<provider>:repositoryEntry`, preserving its signing logic and copied compatibility metadata.
4. Root `repositoryIndex` depends on every included module's signed entry/package, stages precisely those packages into `build/repo`, and writes one sorted `formatVersion: 1` catalog. Recreate the staging directory to exclude stale artifacts.
5. Reject duplicate IDs/names/package filenames, manifest-entry mismatches, missing packages, and invalid digest/signature/key combinations before publishing. Add a small Gradle integration test for two modules and the aggregate index, including a stale-package case.
6. Root `check` runs offline tests and manifest checks without signing keys. Publishing is a separate explicit task.

Use one persistent publisher Ed25519 pair for this repository initially. Keep the template's explicit key-generation task and refusal to overwrite/incompletely replace a pair. Ordinary build, test, and CI tasks must never generate production keys. Grayjay's RSA script-signing identity is not reusable here.

## 3. Mise workflow

Proposed tool declaration:

```toml
[tools]
java = "openjdk-21.0.2"
gradle = "9.5.1"
```

Use the specified OpenJDK 21.0.2 distribution and Gradle 9.5.1; commit both mise lockfile entries. Normal tasks use mise's pinned standalone `gradle`. Build-logic tests use `-p buildSrc`. Only the explicit `sdk` export task uses the upstream wrapper from a clean checkout matching `SDK_COMMIT` (default `build/sdk-source`, optionally `WIZESTREAM_DIR`), verifies `SDK.sha256`, then installs the JAR into `.sdk/`. CI checks out that exact upstream commit only on an SDK cache miss; no hosted SDK URL is required. Keep Kotlin pinned in the build configuration. No Node, pnpm, JS bundler, or Android Gradle Plugin is needed for the plugin build itself. Exporting the host SDK still uses the host's Android build and its prerequisites.

Use `ANDROID_HOME` or ignored `local.properties` for the Android SDK. Supply `PLUGIN_SDK_JAR` through the environment/ignored `mise.local.toml`, pass `-PpluginSdkJar`, or place the artifact at `.sdk/wizestream-plugin-api.jar`. Normal tasks must not resolve SDK paths through sibling source checkouts. `WIZESTREAM_DIR` is only for explicit SDK export and must identify a clean checkout matching the pin. SDK generation and the declared minimum host are both WizeStream 1.56.0. The rebuilt package needs minimum-host/API-24 device acceptance; the earlier phone smoke receipt remains historical evidence only. Keep `SDK_COMMIT` and `SDK.sha256` with release receipts.

Implemented mise tasks:

| Command | Purpose |
| --- | --- |
| `mise install java gradle` | Install the locked standalone Java and Gradle toolchain. |
| `mise run sdk` | Optional: export the SDK using app source and copy it to `.sdk/wizestream-plugin-api.jar`; normal development can use an existing JAR instead. |
| `mise run check` | Root Gradle `check`: deterministic tests and manifest validation. |
| `mise run test -- quranicaudio` | Run one provider's offline JVM tests. |
| `mise run build -- quranicaudio` | Build one unsigned `.ppp`. |
| `mise run build-all` | Build all implemented providers, without private keys. |
| `mise run test-live -- quranicaudio` | Opt-in upstream integration/media reachability tests. |
| `mise run test-build` | Isolated native Gradle packaging/signing/catalog integration for all providers plus a fixture. |
| `mise run generate-key` | Explicit first-time publisher-key creation. |
| `mise run repo` | Sign all included providers and assemble `build/repo/index.json` plus packages. |

Keep mise tasks thin; Gradle owns build dependencies and catalog generation. Provider arguments must select an included module rather than becoming unchecked shell fragments. Normal tests/builds consume the exported SDK; they must not silently rebuild the entire Android app.

The first slice exported the SDK successfully from the existing sibling host. Standalone development now consumes an external or ignored local SDK artifact instead of depending on that checkout. Machine-specific SDK locations remain outside committed configuration.

## 4. Grayjay behavior → native extractor mapping

| Grayjay surface | WizeStream implementation |
| --- | --- |
| `source.enable`, settings | Service construction plus profile-bound `context.getPreferences()`. |
| `saveState`, JS globals/cache | Service-instance caches; persist only useful bounded catalog state through supported preferences. No process-global/profile-crossing cache. |
| `getHome` | `KioskList` / provider kiosk extractor where the provider has a home feed. Archive.org remains search-first. |
| Search, channel search, playlist search | `SearchExtractor` with stream/channel/playlist results and host filter objects; separate result modes where appropriate. |
| Suggestions | `SuggestionExtractor`. |
| `isContentDetailsUrl`, content details | Strict `LinkHandlerFactory` and `StreamExtractor`. |
| Channel, contents, playlists | Channel link handlers, `ChannelExtractor`, and `ChannelTabExtractor`. |
| Playlist details | Playlist link handler and `PlaylistExtractor`. |
| JS pagers | `ListExtractor.InfoItemsPage` and serializable `Page` continuation data. |
| Direct MP3/MP4 | `AudioStream` / `VideoStream`, correct media format and stream type. |
| HLS/live | Host stream delivery/manifest APIs, live stream type, required request headers; verify actual playback. |
| Chapters and subtitle sources | `StreamSegment` and `SubtitlesStream`, including timed Quran text. |
| Related content | Stream extractor related-item results. |
| Grayjay `http` | Host downloader, nanojson for JSON, jsoup for HTML; retain meaningful upstream headers and POST bodies. |

Do not mechanically translate HTML regexes or Grayjay model wrappers. Reuse provider endpoint knowledge, identities, URL rules, catalog structure, and expected behavior, using native parsing and host types.

For each provider, inventory its source, config settings/allowed domains, shared helper dependencies, and live tests before coding. The current Grayjay tests are behavioral references, not portable test code; JS constructor assertions and the Grayjay runtime harness must be replaced.

### Gaps that need explicit handling

1. **Dropdown settings:** The inspected host supports only string and Boolean settings. Preserve choices using validated string values with documented options/defaults (for example language `ar`, home mode `radios`) or native content filters/kiosks. Do not silently discard existing choices or publish unsupported `Dropdown` declarations. A host dropdown feature would be a separate change.
2. **External-media handoff:** Nine providers construct Grayjay nested-media objects. For YouTube, a JVM probe against the pinned 1.56.0 SDK confirmed a native handoff: construct a `StreamInfoItem` with the built-in YouTube service ID and source URL, and return it directly in a page or through `collector.addAll`. Do not use the plugin's `collector.commit`, which stamps the plugin service ID. Mixed IDs and timestamped URLs survived page construction and Java item serialization; routing selected the built-in YouTube extractor and parsed the URL playback offset without network access. Host source confirms item navigation and queues use each item's service ID. This opens native YouTube details/playback, not a browser, but changes item attribution/history to YouTube; it is not transparent delegation or a seamless cached-audio/video switch under the original provider identity. Actual Android playback, playlists, and saved-state behavior remain untested. Mixlr/Cloudflare resolution remains separate work; installing one plugin must not silently require another plugin. Any required host change needs separate approval.
3. **Channel-local search/peek:** Do not assume Grayjay's dedicated methods have matching host UI hooks. Preserve normal channel tabs/subscription behavior, expose supported filters/search modes, and document any remaining UI gap per provider.
4. **Synthetic URLs:** Existing sources use URLs such as `quranicaudio://surah/1/112` and `mp3quran://track/...`. Preserve useful stable identities and direct-media/public URL recognition, but verify synthetic schemes in host history, playlists, serialization, and sharing. URL acceptance must be local and strict, not perform catalog network requests.
5. **Quran granularity:** MP3Quran, Quran.com, and QuranicAudio are full-surah streams. EveryAyah and AlQuran.cloud are ayah streams grouped into surah playlists. Do not concatenate or pretend to offer continuous-surah files.
6. **Subtitles:** Prove that generated timed text works through the host subtitle API; do not assume Grayjay subtitle callbacks/data URLs can be copied unchanged. Fetch Quran text lazily. Preserve ayah chapter labels as an independent navigation surface.
7. **Host baseline:** Native API `2.0` alone does not guarantee every current SDK method exists in the released host. Choose and pin the supported upstream/fork baseline, export its SDK, and set honest `minHostVersionCode` values. The template's `1052000` is a starting point, not evidence of compatibility with all APIs in the inspected checkout.

## 5. Port order: original 25-provider inventory

Order is based on inspected source complexity and playback risks, not a claim that upstream sites are currently healthy. The waves are the original inventory; Internet Archive and Baheth no longer need separate ports (see below). Complete and test each plugin before adding it to the published catalog.

| Wave | Providers | Focus |
| --- | --- | --- |
| 1 — vertical slice | `quranicaudio` | Small JSON catalog; direct MP3; reciter channels; upstream-accurate full/partial surah playlists; section feeds, search, suggestions, pagination, stable URLs. Establish the full build/install/update path. |
| 2 — Quran providers | `mp3quran`, `qurancom`, `everyayah`, `alquran-cloud` | Shared Quran naming/search; moshaf/edition distinctions; full-surah versus ayah behavior; language settings; MP3Quran radio/TV/tafsir/video modes and timed chapters/subtitles. MP3Quran is not a trivial MP3-only port. |
| 3 — direct-audio/API and website providers | `drosuae`, `alfiqh`, `binothaimeen`, `islamhouse`, `saleh-af`, `drosq8`, `shkhudheir`, `alukah`, `islamweb-audio` | API pagination, POST search, HTML parsing, series/playlists, URL validation, and audio attachments. IslamHouse's existing embedded API credential needs usage/redistribution review before publication; do not treat it as a protected secret in shipped code. |
| 4 — mixed/live and cross-service providers | `mixlr`, `archiveorg`, `albadr`, `tvquran` | Live/offline handling; Archive file formats, direct file hosts and item playlists; establish Mixlr and YouTube handoff behavior. Archive stays without a fabricated home feed. |
| 5 — mixed-content providers (Tilawat implemented) | `midad`, `binbaz`, `tilawatalharamain`, `jeman`, `alqasim`, `baheth`, `sunnahwadeha` | Inertia/embedded page data, scholar/collection navigation, transcript/timestamp search, and nested YouTube/live content. |

The YouTube handoff now has a successful SDK-level probe; apply it in the first dependent provider and verify actual playback and saved-state behavior before claiming full runtime parity. Other nested-content gaps should be resolved before their dependent ports rather than deferred until wave 4. Later waves can proceed independently once shared packaging and API assumptions are proven.

### Covered outside the porting backlog

- **Internet Archive (`archiveorg`)** — use the existing [native WizeStream plugin](https://github.com/wizdom13/InternetArchive-WizeStream-Plugin), not a duplicate port. Both implementations support public audio/video search, item playlists and direct file playback. The native plugin returns item playlists from search and uses explicit original/derivative metadata to group alternate encodings. Our Grayjay implementation additionally exposes creator browsing, separate recording and playlist search, media filters, sort options and suggestions. Revisit those gaps upstream only if needed.
- **Baheth (`baheth`)** — migrated to Faqieh. Use the existing Faqieh provider; no separate Baheth port is planned.

### Deferred validation

- **Mixlr** — skip the standalone port for now; retain AlBadr’s existing integration.
- **Alukah** — audiobook-only prototype implemented and tested against local HTML snapshots. Public catalog and book metadata requests returned HTTP 403 with a Cloudflare challenge on desktop, while a sample MP3 was reachable. Keep the provider opt-in until ordinary WizeStream access works on Android. See [`plugins/alukah/README.md`](plugins/alukah/README.md).

### Additional provider backlog

- **Quranpedia (الموسوعة القرآنية) — implemented for whole-surah playback.** Use the documented, unauthenticated [`GET /v1/reciters`](https://api.quranpedia.net/v1/reciters) as the runtime catalog. A live request returned HTTP 200 and a top-level array of 261 reciter groups (374 collections: 297 by surah and 77 by ayah), matching the `data` array of the sampled [official dump](https://api.quranpedia.net/dumps#sec-reciters). Each entry includes its collection ID, narration, recitation type, available surahs and audio server URL. The [provider](plugins/quranpedia/README.md) fetches the catalog at runtime for reciter browsing, search, paginated surah feeds and playlists that preserve partial collections. Ayah playback is deferred. No dump or recordings are bundled.
- **FAQieh** — additional provider outside the 25 Grayjay ports; [API reference](https://faqieh.com/api), [OpenAPI specification](https://faqieh.com/api-docs/openapi.yml). The owner prioritized it as the second provider; implementation is under `plugins/faqieh`, version `1 / 0.1.0` after the owner-requested unpublished version reset, with current features retained; not yet released.
  - **Implemented:** Audio/Video feeds; recording, speaker, channel, playlist and transcript search; speaker/channel Tracks/Videos/Playlists tabs; paginated playlists; profile-bound video preference and bounded metadata cache; native cached audio with lazy SRT URLs and a Play video Related-item shortcut; built-in YouTube handoff with the Arabic صوتي suffix for uncached audio; Listen/Video selection remains manual. Ten recording feeds include eight documented topic keyword searches; three separate native channel-style directories expose all speakers, channels and playlists and can be followed/pinned as Channel home tabs. Missing video never substitutes cached audio. Bounded Mofied sessions are deliberately excluded: a normal extractor cannot enforce their ordered reminders and active-time policy. No host changes or separately installed YouTube plugin were added.
  - **Fit:** public, read-only `/api/v1` JSON endpoints for speakers, channels, playlists, media, cross-type search, and timed transcripts. No authentication or embedded API credential is required. Catalog browsing and cached-audio playback have high feasibility and medium expected implementation complexity.
  - **Verified live:** catalog listings, media detail, media/transcript search, and paginated transcript segments. One API-provided `files.faqieh.com` audio URL returned HTTP 206 for a 32-byte range with `audio/webm`, independently of YouTube playback. The documented `/mofied/session` endpoint also returned direct video URLs; one `shorts.faqieh.com` HLS master manifest was fetched and exposed H.264/AAC variants at 480x852, 720x1280, and 1080x1920.
  - **Playback qualification:** `platform: youtube` does not imply handoff is necessary when `audio_url` is present, but some sampled items have no cached audio. The standard `/media/{id}` response inspected exposes `audio_url`, not a general video URL. Direct video is provided separately through `/mofied/session` items' `playback.url` and `playback.mimeType` (documented HLS/MP4), for eligible published shorts. That endpoint returns an ordered session with reminders and an active-time policy, which clients must honor; it is not an unrestricted per-record video resolver. Direct video for arbitrary catalog records remains unverified, and uncached YouTube content requires the host's built-in extractor. Generic plugin transport does not preserve all native YouTube request semantics, so the owner chose whole-extractor/item handoff instead of a host change. YouTube playback therefore uses its own captions and manual Listen/Video switch, not merged FAQieh transcripts. Do not advertise every catalog record as directly playable or silently discard uncached records.
  - **API constraints:** follow returned `next_page`; searches require at least three searchable characters and stop at page 100. Documented per-IP limits include 300 requests/minute per controller, a shared 60 searches/minute allowance, 60 paginated transcript reads/minute, 10 full-transcript/download exports/minute, and 10 Mofied session plans/minute. Respect `Retry-After`, use embedding to avoid per-item lookups, and fetch/cache subtitles lazily. TXT/SRT/PDF exports are documented; exports, Android playback, overall cached-audio coverage, and usage/artwork permissions were not verified.

## 6. Testing and acceptance

### Offline checks on every change

- Small Kotlin/JUnit tests using captured minimal JSON/HTML fixtures and a fake host downloader; no default dependency on live sites.
- URL acceptance/rejection and ID round trips, including unrelated hosts, malformed IDs, surah/ayah bounds, encoded paths, and overlapping stream/channel/playlist routes.
- Provider parsing, Arabic search normalization, empty/missing data, upstream HTTP/parse failures, supported settings/defaults, and page continuation without repeated or skipped items. Do not materialize entire ayah catalogs for a first page.
- Search, channels, playlists, stream formats/types, related items, and profile-local settings/cache behavior for the features actually implemented.
- Aggregate catalog/signature tests, two-provider filename/identity isolation, absence of host classes, and no keys inside artifacts.

Use existing Grayjay live tests as acceptance checklists, including their known limitations. A reachable media URL or a successfully constructed extractor is not proof that Android playback works.

### Opt-in live checks per provider

Exercise catalog/home where present, representative search/filter results, next page, channel, playlist, details, and a small ranged media fetch. Check HLS manifests without downloading whole streams; distinguish upstream failures from deterministic parser regressions.

### Android coverage follow-up

The owner chose to retain the current setup without adding emulator automation. These checks remain unverified and are not enforced by the automated release workflow. For full baseline coverage, test on Android API 24 and a minified release of the chosen host baseline:

1. Install two plugins from the generated signed catalog; restart and confirm both service identities/icons.
2. Browse/search, open public and synthetic URLs, follow channels/series, play audio/video/live where advertised, seek, use background playback, and advance playlists.
3. Verify chapters/subtitles and external-provider handoff where implemented.
4. Switch profiles and confirm preference isolation; restart/reopen saved history and playlist entries.
5. Update one plugin with the same key/ID and higher version code; verify the other plugin and saved content are unchanged. Confirm a wrong-key update is rejected.

Do not publish a provider with advertised but stubbed extractors. Document a deliberate parity gap before shipping it; do not silently remove existing provider functionality from the target scope.

## 7. Publication, versions, and licenses

- PR CI: install tools through mise, obtain/build the pinned SDK, run offline checks, and build unsigned packages. Never expose production signing keys to PR jobs.
- Release CI: push a `vX.Y.Z` catalog tag from the default branch to build/test/sign automatically with the existing protected publisher pair. A separate write-permission job downloads the exact signed artifact by ID, verifies it against the latest published catalog, and automatically publishes the full asset set as Latest. GitHub CLI keeps uploads in a draft until complete. No post-sign package mutation, manual promotion, or published-asset replacement.
- Keep the index and packages in the same release directory so relative `package` URLs resolve. A stable `releases/latest/download/index.json` link is usable only when every release contains its complete catalog and all referenced packages, including unchanged providers.
- Version providers independently. Shared-source changes require version bumps for every published provider whose package changes. Never republish different bytes under an already published plugin version.
- Do not commit build outputs/private keys. Keep source, fixtures, lockfiles, public installation instructions, and release/source attribution in Git.
- **License difference:** Grayjay source has an **AGPL-3.0** license file; the template/host carry **GPL-3.0-or-later** notices. Preserve both sets of attribution and applicable license texts; do not simply relabel translated Grayjay code as GPL-only. Choose accurate notices for derived/new files and document the GPL/AGPL combination and corresponding-source obligations before distributing binaries. Check icon/dependency licenses too.

## First implementation milestone

Implemented: mise toolchain/tasks, shared Gradle packaging/signing/catalog convention, **QuranicAudio** with fixture tests, and README build/install instructions. Signing/catalog unit tests combine two temporary ZIP fixture packages; the opt-in build integration test also packages and signs two native Gradle modules in isolation. There is no published fake provider. The SDK export, offline checks, live catalog/media check, and unsigned native package build have run successfully.

Device coverage remains limited to the reported Android 14 smoke test of the earlier build; API-24/minified-1.56.0, profile/saved-state, and update receipts are unverified. The owner chose to keep the current setup without new emulator infrastructure. Automated CI, signed catalog publishing, and disposable update packages are implemented. The owner authorized provisioning the existing signing pair, and the first private catalog `v0.1.0` passed the full release workflow and independent downloaded-artifact verification. Local check/build commands still never provision secrets or publish releases. Faqieh is implemented as the second real provider, with fixture/live checks and native packaging, but is not yet released or accepted on Android. Its YouTube routing is covered at the SDK/JVM level, not actual Android playback. MP3Quran remains the next planned Grayjay port; extract only code it actually shares. Nested-provider behavior and license/credential publication requirements for later providers remain unresolved.
