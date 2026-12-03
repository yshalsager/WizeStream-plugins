# WizeStream plugins

Native Kotlin plugins in one repository: one independently versioned `.ppp` per provider and one combined installation catalog. The original provider plan ports behavior from [grayjay-plugins](https://github.com/yshalsager/grayjay-plugins), not its JavaScript runtime. Faqieh is an additional native API integration.

**Source versions:** QuranicAudio is `4 / 0.1.3` so it can update the published v1 and the signed v3 test build. All other plugin manifests are `1 / 0.1.0`. Versions and paths in the validation notes below refer to earlier signed test builds or the existing public release, not to the current source manifests. The reset is not an in-place downgrade. Before distributing new packages as updates, use version codes higher than those already distributed; never replace the published QuranicAudio v1 bytes.

## First slice: QuranicAudio

Implemented under [`plugins/quranicaudio`](plugins/quranicaudio):

- Five Arabic home feeds: **المكتبة الصوتية، التلاوات، تراويح الحرمين، الروايات الأخرى، التلاوات مع الترجمة**. Version **3 / 0.1.2** now paginates actual available surahs across each feed's reciters instead of sampling surah 1. Reciter manifests are loaded only as needed for the current page; no whole-library metadata crawl.
- Reciter channels, tracks/playlists channel tabs, and suggestions.
- Audio, reciter, and playlist search; section, surah, and reciter filters. Reciter filter choices become available after the catalog loads or a saved catalog is restored; opening the filter UI never initiates networking.
- Full-surah MP3 playback sources, public/direct-media URL recognition, and related tracks.
- Paginated playlists based on the website's actual MP3 file lists, including partial recitations, with serializable continuation URLs. Counts remain unknown until the file list is loaded.
- File availability and durations loaded when a page reaches a reciter or when opening that reciter/playlist, with a service-local cache for 16 reciters. Tracks with missing timings remain playable; failed file-list requests can be retried.
- Stream details use cached file metadata only: playback never waits for a per-reciter metadata request, even if another reciter is loading.
- Profile-bound, 24-hour persisted catalog cache; malformed or expired saved state is refetched.

Audio search now paginates actual tracks from matching reciters; surah filters and searches such as `Surah 112` restrict those results. Root Tracks uses the same full recording browser. Unknown reciter queries return no results rather than an unrelated fallback reciter. Ayah playback, chapters, subtitles, and comments are not QuranicAudio features. The service bundles the website's own icon from `https://quranicaudio.com/favicon.svg`, adapted to a transparent monochrome mark for host tinting; the unchanged source, adapted SVG, and provenance are under `plugins/quranicaudio/artwork/`. Duration fields are optional: unavailable timings remain unknown rather than hiding real files. Cold stream details may report an unknown duration; opening the reciter or playlist populates the timing cache. If the website's file list is unavailable, browsing that reciter/playlist shows an error instead of inventing 114 tracks; direct playback still works without that metadata. Broad feeds and audio search verify actual file membership, with up to 24 tracks and five reciter manifests per raw page; sparse provider scans stop explicitly. Host-blocked search retries follow the SDK's four-page limit (at most twenty manifests per public search call). Related items and direct playback remain cached-only. Metadata is streamed, closed and capped at two MiB, without network I/O under cache locks. The host displays a running playlist duration with `+` while additional pages remain.

**Status:** the first release, [v0.1.0](https://github.com/yshalsager/WizeStream-plugins/releases/tag/v0.1.0), is publicly available through the automated release workflow. The owner confirmed the five-feed/partial-playlist/playback-metadata build on Android 14/API 34, recalling WizeStream approximately 1.55, before the minimum-host change. The rebuilt 1.56.0+ candidate has not been device-tested; API-24, minified-host, profile/saved-state, and update compatibility remain unverified. The owner chose to keep the current setup without adding an emulator workflow. See [`RELEASE_CHECKLIST.md`](RELEASE_CHECKLIST.md) for evidence and release setup. Native API 2.0, WizeStream **1.56.0+**, Android **7/API 24+** remain declared requirements.

Signed QuranicAudio update: `build/testing/quranicaudio-v3/index.json`, with `quranicaudio-3.ppp` alongside it. Legacy **Featured / root / مختارات** IDs, feed URLs and old candidate-offset continuations remain supported; new cursors identify the reciter and next surah. Existing direct reciter/playlist offsets are unchanged. See the [provider README](plugins/quranicaudio/README.md).

See [`PORTING_PLAN.md`](PORTING_PLAN.md) for all 25 providers and remaining work, especially nested YouTube/Mixlr content.

## Faqieh: implemented, not yet released

**Stock-host approach:** the owner chose native YouTube handoff with the player's manual **Listen ↔ Video** switch rather than a host change. Cached FAQieh audio keeps FAQieh details and transcript tracks; YouTube playback uses YouTube details/history/captions. The plugin cannot automatically enter Listen, merge FAQieh transcripts into handed-off videos, or preserve the live player position across a source switch. No host changes are required for this approach.

[`plugins/faqieh`](plugins/faqieh) adds a separate plugin, current local version `5 / 0.1.4` (Arabic content labels; earlier unpublished reset/test builds preserved), using the public [Faqieh API](https://faqieh.com/api):

- Ten main feeds: **Audio**, **Video**, **Tafsir**, **Hadith**, **Fiqh**, **Seerah**, **Aqeedah**, **Usul al-Fiqh**, **Arabic**, and **Tazkiyah**. The eight topic feeds use `تفسير`, `الحديث`, `الفقه`, `السيرة`, `العقيدة`, `أصول الفقه`, `العربية`, and `تزكية` with the public media-search API. These are keyword searches, not formal API categories. Topics follow the profile's video preference; existing feed URLs remain unchanged.
- Seven search modes: audio, video, speakers, channels, playlists, transcript audio, and transcript video. Queries shorter than three searchable characters return no results locally; empty catalog searches can browse collections. Continuations follow returned page numbers, with the API's 100-page search boundary enforced for searches and topic feeds. Main feeds accept recording cards only. Separate **Speakers**, **Channels** and **Playlists** browse pages use native channel tabs with correctly typed entity cards, not incorrectly typed recording cards.
- **Browse speakers / channels / playlists** links appear first in the corresponding entity search results and in cached-audio Related items. Each opens a paginated directory; selecting an entry opens the existing speaker, channel or playlist page. Follow/subscribe to a directory and add it through the host's **Channel** home-tab chooser to pin that section. Directory headers are explicitly labelled `Faqieh — Speakers`, `Faqieh — Channels`, or `Faqieh — Playlists`, not real speakers or source channels. Keep the host's Channels/Playlists channel tabs enabled; those native tabs display the lists. Direct URLs inside WizeStream: `https://faqieh.com/ar/speakers`, `https://faqieh.com/ar/channels`, `https://faqieh.com/ar/playlists`. These three sections are channel-style home tabs, not entries in the recording-feed picker.
- Speakers and source channels expose **Tracks**, **Videos**, and **Playlists** tabs. Playlists are server-paginated and keep the API's total recording count rather than reporting the first page's size.
- Audio mode plays FAQieh's cached audio when present. Uncached YouTube audio cards use the suffix **صوتي** and open the built-in YouTube player; select its Listen/Video control manually. Video mode uses YouTube playback and never substitutes cached audio when video is unavailable. Unsupported recordings stay visible as unavailable. No separate YouTube plugin or browser is required.
- Cached-audio details put a **Play video — …** shortcut first in Related items when a supported video source exists. It hands off to the native YouTube service with correct ownership and channel links. It retains the recording link's original timestamp, not the current player position, and is not a two-way seamless toggle. **Keep “Auto-enqueue next stream” off** (the host default): the host treats this Related card as an autoplay candidate and could replay the same recording on YouTube automatically if auto-enqueue is enabled.
- Timestamped transcript search avoids per-result detail requests. Cold Faqieh links resolve current API metadata before choosing cached audio or native YouTube handoff. Cached-audio original URLs preserve explicit audio mode and timestamp through reloads.
- Cached audio exposes available **FAQieh SRT languages** to the normal foreground player's native CC selector. Browsing does not download transcripts; the player requests exports when used. YouTube handoff uses **YouTube captions**, not FAQieh transcripts. WizeStream 1.56's Listen/visualizer, background and car modes disable text tracks, and its audio resolver does not merge sidecars. This plugin does not change those host behaviors or generate missing translations.
- **Prefer YouTube video**, a profile-bound Boolean setting, selects topic-feed playback mode, the default channel tab, playlist mode, and handling of shared links. Explicit Audio/Video feeds, tabs, and search filters retain their own modes.
- A service-local, 16-response, five-minute metadata cache; fresh stream resolution; `Retry-After` cooldown on API rate limits; cached-only related items. Neither the provider nor ordinary CI needs an API key.

**Scope:** bounded Mofied sessions are not included. Although that endpoint provides direct HLS/MP4 videos, its ordered reminders and active-time policy cannot be faithfully represented as an ordinary unbounded extractor feed. The standard recording API does not expose a general direct-video URL; this implementation uses its YouTube source when available. Fixture tests cover routing, the Arabic audio label, video-unavailable errors, mixed-service shortcuts, topic queries/pagination, SDK StreamInfo subtitle attachment, original-URL reload and serialized items. The opt-in live check covers all ten recording feeds, all three directory APIs, cached audio and SRT export, not YouTube media playback. SDK checks cover directory metadata, typed pages, saved mode, continuations and leaf navigation; the owner reports that version 3 works. Exact host/Android versions and individually enumerated playback, pinning, restoration and upgrade checks were not separately recorded or independently device-verified. Do not copy native YouTube stream DTOs under FAQieh ownership: the generic plugin transport does not preserve YouTube's client-specific POST, user-agent and range-query behavior.

The icon is the website's actual symbol, adapted for host tinting; provenance and the unchanged SVG are under `plugins/faqieh/artwork/`. Artwork redistribution permission remains unreviewed. No Faqieh release has been published, and QuranicAudio's released version/bytes are unchanged. The current package path is `plugins/faqieh/build/plugin/faqieh-5.ppp`. The owner previously reset the unpublished source version from test version 4 to `1 / 0.1.0` without reverting features; the current Arabic-label candidate is v5, above every earlier supplied test version. That earlier v1 reset was **not** an in-place upgrade for test versions 1–4; the current v5 can update those same-publisher versions without a downgrade. Existing signed test bundles remain preserved under `build/testing/`; no downgrade, uninstall or phone changes were performed. Existing saved YouTube items remain YouTube items.

## Tilawat Al Haramain: implemented, unpublished

[`plugins/tilawatalharamain`](plugins/tilawatalharamain) adds an independent version `8 / 0.1.7` native provider: **65 real recording feeds** (four original Recent/Random feeds plus 61 Quran collections: 34 Makkah / 27 Madinah), **تصفح مكة** / **تصفح المدينة** browse pages, preserved nested categories, actual direct-category playlists, public-form recording search, collection-index search, MP3 metadata and optional native YouTube handoff. Add a **Feed/Kiosk** home tab, choose Tilawat, then the desired collection; these recording feeds do not require Follow or a Channel tab. Collection labels/IDs are a reviewed offline snapshot, while current recordings are fetched only for the selected collection. The separate city browse pages list **المصاحف والقراء**, **الفروض**, **التراويح**, **المنوعات**, in that order; find both cities and all eight section shortcuts in MP3 Related, then Follow and pin as **Channel** tabs if desired. Directories remain directories, not recording feeds. Audio-only recordings remain usable under video preference. **Keep host auto-enqueue off** for the Play video Related card; it preserves the original link timestamp, not live player position. Handed-off details/captions and manual Listen/Video control belong to YouTube.

Site forms/pages use a provider-private, fixed-origin HTTPS transport because the pinned host ignores per-request redirects and poisons URLConnection's global TLS defaults. Every connection instead uses the original platform/app certificate validator, hostname-aware Android validation and mandatory exact-apex DNS SAN authentication during the handshake, actual no-redirect enforcement, streaming limits, and the installed default proxy/authenticator policy. Version 8 removes legacy root augmentation: certificate policy is preserved on every API level, and an older Android 7 trust configuration lacking the site's chain fails closed rather than replacing that policy. Anonymous sessions/cookies are isolated per mosque/profile, never persisted or passed to media; reused sessions reconfirm the mosque before uncached GETs. Feed/channel/playlist views share category caches, and playlist parent labels/links agree. Earlier fixes retain lazy canonical reciter links, supported Top4Top MP3 sources and whole-native YouTube channel handoff. Fixture loopback TLS/proxy tests and real-site tests use the production transport; 47 offline tests and live opening of all 65 feeds passed. Read the [provider documentation](plugins/tilawatalharamain/README.md) and [validation record](plugins/tilawatalharamain/VALIDATION.md) for precise policy, known parity limits and artwork provenance. The owner reports version 2 working after its Android hostname-aware trust fix; later updates still need device acceptance. External `/c/` shares can still be claimed by built-in PeerTube; navigate in-app or share a recording URL. Use Follow/Unfollow on opened pages because raw card menus can misreport subscription state. Android/API-24 execution and live YouTube playback remain unverified. Signed local test bundles use the existing publisher; the public catalog/release is unchanged. No host/SDK changes or developer device operations occurred; automated signing tests use disposable fixtures only.

## Shawared: implemented, unpublished

[`plugins/shawared`](plugins/shawared) adds an independent **4 / 0.1.3** audio provider (Arabic content labels; earlier unpublished reset/test builds preserved): **36 main feeds** (Recent, 22 Arabic themes, 13 reciters), Arabic/English metadata search, poet/reciter directories and Tracks tabs, direct M4A playback, verse links, and **inline Arabic timestamped transcripts** generated from Shawared's poem text and half-verse timings. Open **Transcript** in the host's description/details section to read, search, copy or tap a line to seek. This uses the existing transcript feature, not caption overlays in Listen/background/car mode; no host changes or subtitle server are required.

The provider uses `https://shawared.com/content/v1/` and `https://audio.shawared.com/`, with a profile-bound one-hour catalog cache, bounded bundle cache and serializable local paging. Directory shortcuts appear in people search and Related; follow/pin them as **Channel** home tabs. It does not expose Shawared's device-local playlists or implement its reading/memorization UI. Full details, limitations and validation commands are in the [provider README](plugins/shawared/README.md).

Offline SDK/serialization tests, an opt-in live check of all 36 feed lists and native packaging checks are covered. The owner reports v1 working perfectly; exact host/Android versions and individually enumerated checks were not recorded. The current candidate's new feed picker entries and concurrent-cache fix have not been device-retested. The earlier v1 reset was not an in-place upgrade for test versions 1 or 2; the earlier signed v4 could update both. Earlier signed test bundles are preserved, and no device changes were performed. This implementation is not published. Version 4 uses [Shawared's official mark](plugins/shawared/artwork/README.md) adapted for host tinting. Signed update: `build/testing/shawared-v4/index.json`; restart after updating to reload the icon. Shawared text/timings and derived transcripts are CC BY-NC-SA 4.0; recordings have separate reciter rights. **Clarify audio integration permissions and content-license obligations before publishing a combined catalog containing this module.** Published packages and shared packaged notices are unchanged.

## Sunnah Wadeha: implemented, unpublished

[`plugins/sunnahwadeha`](plugins/sunnahwadeha) adds **3 / 0.1.2** for public archived audio: seven Recent/category feeds, Audio/Series title search, site Tracks/Playlists tabs, a pinnable series directory, and server-paginated series in ascending lesson order. Direct Ogg/Opus, MP3 and M4A sources retain exact CDN URLs. Lexical outlines become plain-text descriptions; missing durations and playlist counts stay unknown.

All lesson entry paths apply public-series scope, hidden and scheduled-visibility checks. Fresh filtered detail lookups recheck eligibility instead of trusting a cached card when the plugin resolves playback. Metadata uses bounded streaming reads and a small service-local cache without holding locks during network I/O. The service icon now uses the official calligraphy/ornament adapted for monochrome host tinting; source and provenance are under `plugins/sunnahwadeha/artwork/`. Version 2 updates the earlier v1 while preserving its archived test bytes; restart after updating to reload the icon. **Live/WebRTC, timed transcripts, private institute/account features, standalone book audio and PDF reading are not implemented.** No host changes or new dependencies are required. See the [provider README](plugins/sunnahwadeha/README.md) for URL/sharing and paging limitations, validation and rights. Unpublished and not device-tested; recording/artwork permissions still need review before a public combined-catalog release.

## Arabic content entries — current unpublished candidates

All seven providers expose Arabic main-feed entries, search modes/filter headings and generated browse labels. QuranicAudio now uses Arabic surah titles and available Arabic reciter names; its English search aliases remain supported. Old feed IDs, content URLs, numeric filter IDs, publisher keys and plugin identities are retained. The small [compiled-in label adapter](shared/README.md) accepts old and Arabic picker IDs without a host change or separately installed library. Host-owned channel-tab labels follow the host language; previously cached custom tab titles may need renaming/re-adding. Explicitly selected upstream catalog languages are respected.

| Provider | Current local candidate |
| --- | --- |
| QuranicAudio | 3 / 0.1.2 |
| Faqieh | 5 / 0.1.4 |
| Shawared | 4 / 0.1.3 |
| Tilawat Al Haramain | 9 / 0.1.8 |
| MP3Quran | 4 / 0.1.3 |
| Sunnah Wadeha | 3 / 0.1.2 |
| AlBadr | 4 / 0.1.3 |

Preserved combined signed catalog: `build/testing/arabic-entries/index.json`, with all referenced packages alongside it (including QuranicAudio v2, MP3Quran v3 and AlBadr v3). Their newer updates have separate catalogs listed in their sections. Versions exceed earlier supplied test versions, including Faqieh's v4 and Shawared's v2. Earlier signed test folders and published QuranicAudio v1 bytes are not replaced. This is not a public release or device acceptance receipt; no publication, installation or tab modification is performed automatically.

## MP3Quran: implemented, unpublished

[`plugins/mp3quran`](plugins/mp3quran) provides **4 / 0.1.3** with six native feeds (Radios, Recitations, Recent reads, Tafsir, Videos, Live TV), seven search modes, surah/reciter/riwayah/source/type filters, reciter channels and pinnable browse directories. Moshaf playlists keep actual full/partial surah lists; tafsir chunks and video-type collections retain their own identities. MP3 audio, live radio and direct MP4 use native playback. **Both API-listed TV HLS URLs returned 404 during validation**; TV details report that outage rather than inventing a substitute. Native HLS handling is fixture-tested, not device-verified.

Recitations now browses every actual surah across all moshafs; Recent reads browses the actual surahs of recently updated collections in upstream collection order, not invented recording chronology. Old IDs, feed URLs, language-bound anchors and real playlists remain unchanged. Signed update: `build/testing/mp3quran-v4/index.json`, with `mp3quran-4.ppp` alongside it.

Exact folder-matched **Hafs** tracks can expose inline Arabic WebVTT transcripts and ayah chapters, using a bounded optional metadata budget; audio remains available if text/timing fails. Other riwayat receive no guessed Hafs transcript. Catalog language is a validated profile-bound string setting; primary catalogs persist for 24 hours, optional catalogs are lazy/bounded, and result pages use stable anchors without materializing every track. No host changes, new runtime dependency or YouTube handoff is needed. See the [provider README](plugins/mp3quran/README.md) for precise support, cache/sharing limits, source licenses and validation. Unpublished and not device-tested; recording/timing/artwork terms remain a release gate. The service icon now uses the official MP3Quran mark adapted for monochrome host tinting; source and provenance are under `plugins/mp3quran/artwork/`. Version 2 updates the earlier v1 without replacing its archived test bytes; restart after updating to reload the icon.

## AlBadr: implemented, unpublished

[`plugins/albadr`](plugins/albadr) provides **4 / 0.1.3** with native official MP3 lessons, server search retaining every returned result, category/series directories, and ordered paginated series playlists. Six main entries include a full paginated **المكتبة الصوتية** (upgrading the old default), genuine homepage previews and selected links, paginated lecture/sermon feeds, and **البث المباشر**. Saved English/Arabic default IDs and URLs still work. Root Tracks now uses the same full library. Signed update: `build/testing/albadr-v4/index.json`, with `albadr-4.ppp` alongside it. Follow directories to pin them as Channel home tabs. It parses server-rendered HTML with host-provided Jsoup; no host changes, browser bridge or extra runtime dependency.

The live entry resolves AlBadr's public Mixlr broadcast directly, with owner/privacy/live/relationship checks and explicit offline handling—no separately installed Mixlr plugin or always-live placeholder. AlBadr was offline during validation; a different real public Mixlr broadcast's direct audio was sampled successfully, which is not an AlBadr on-air or Android playback receipt. Real official detail/series/file URLs remain usable; no transcripts or missing durations/dates/counts are fabricated. See the [provider README](plugins/albadr/README.md) for precise paging, cache, sharing and live limits. Unpublished/not device-tested; artwork/content/integration terms remain a release gate. The service icon now uses the original البدر calligraphy extracted from the official header wordmark for monochrome host tinting; source and provenance are under `plugins/albadr/artwork/`. Version 2 updates the earlier v1 while preserving its archived test bytes; restart after updating to reload the icon.

## Ibn Uthaymeen: native candidate

[`plugins/binothaimeen`](plugins/binothaimeen) provides **2 / 0.1.1**: a full paginated **المكتبة الصوتية** instead of the former three-item sample, plus all six main section feeds (**الشروحات العلمية، اللقاءات والفتاوى، دروس الحرمين، المرأة، المحاضرات، الخطب**), official audio search, genuine nested folders, direct-recording playlists, official MP3 and permitted Q&A descriptions. Stable recording UUIDs do not depend on collection context; serialized continuations remove observed page-boundary duplicates without changing server page advancement. Folder shortcuts can be followed/pinned as Channel home tabs. Root-section search is explicitly distinguished from audio search; parent folders are not fake flattened playlists.

Uses the pinned SDK and host-provided libraries, with bounded streaming metadata, a small service-local cache and fresh playback details. Official website lesson/section routes and direct media are recognized; canonical internal UUID links remain plugin navigation. No host changes, new runtime dependencies, fabricated dates/durations/counts or timed transcripts. The actual official book-mark icon is adapted for transparent monochrome tinting with unchanged source/provenance. See the [provider README](plugins/binothaimeen/README.md) for precise paging, sharing and cache limits. Signed update: `build/testing/binothaimeen-v2/index.json`, with `binothaimeen-2.ppp` alongside it. All older packages/catalogs remain preserved. Seven picker entries now expose the library and all six roots; empty audio search exposes the six folders directly. Bounded lazy traversal keeps real folder navigation, old feed IDs/URLs and direct collection playlists intact. Twenty-three offline tests, the expanded official live check, root check, native DEX/signing/catalog integration and final signed verification passed; read-only review is clean. Device acceptance and content/artwork/integration rights remain release gates.

## Bin Baz: native candidate

[`plugins/binbaz`](plugins/binbaz) provides **2 / 0.1.1** with five Arabic recording feeds, pinnable section directories, genuine paginated book/lecture series, working fatwa/audio/series keyword search, official MP3 and readable Q&A/lesson descriptions. Explicit reference URLs avoid the site's ambiguous bare numeric legacy routes; saved continuations retain full canonical URLs because reference redirects discard page queries. Search uses the public `reference`, not its different internal `id`, without per-card detail requests.

The book/lecture feeds now paginate across their actual series rather than stopping at three samples. Their old IDs/URLs remain accepted while picker labels drop **— مختارات**. Empty audio search browses both audio sections. Real collections remain separate playlists. Known text-only مجموع الفتاوى is not a recording feed, and any text-only search result reports no supported audio on open. No host changes, new runtime dependencies, video/live, fake timing/date or generated transcript. Official calligraphy is preserved in a monochrome icon with source/provenance. See the [provider README](plugins/binbaz/README.md) for precise support and validation limits. Signed update: `build/testing/binbaz-v2/index.json`, with `binbaz-2.ppp` alongside it. Twenty-three offline tests, the expanded official live check, root check, native DEX/signing/catalog integration and final signed verification passed; read-only review is clean. Earlier packages and catalogs are preserved. Device acceptance and content/artwork/integration rights remain release gates.

## كنوز العلم (Kalelm): owner-tested local six-feed candidate

[`plugins/kalelm`](plugins/kalelm) implements **1 / 0.1.0**, displayed as **كنوز العلم**, the official successor announced by DrosUAE. Four updated Arabic feeds use Kalelm; Quran and منظومات remain explicitly labelled DrosUAE archives. Real speaker/series taxonomies preserve hierarchical browsing and genuine collection playlists. Audio and taxonomy search are paginated; raw WordPress headers prevent truncation after unsupported rows are filtered. Source namespaces keep the two sites' numeric IDs separate; public slugs reopen by canonical IDs. No host change, new runtime dependency or invented timing/recording date.

The [provider README](plugins/kalelm/README.md) records exact scope and network evidence: initial current API requests returned **521**, but a later controlled comparison returned identical current JSON with **200** to Python and Java; the archive returned **200** to Python and **403/challenge** to Java. That desktop result does not establish Android failure. At the owner's request, both archive feeds remain in the signed local device candidate: `build/testing/kalelm-v1/index.json`, with `kalelm-1.ppp` and a `DEVICE_TEST.md` record alongside it. The original publisher is retained and signed-catalog verification passed. The owner subsequently tested the signed v1 candidate and reported **"tested, all works"**; all six feeds remain enabled. Device model, Android/WizeStream versions and individually enumerated checks were not recorded; no developer-side device operation was performed. The 22 offline tests, root check (250 provider tests), native DEX packaging and disposable signing/catalog integration passed; final code review is clean. No challenge bypass or host change was made. Official successor artwork/provenance is included. Broader device/version coverage and content/artwork/integration rights remain release gates.

## Quranpedia: native candidate

[`plugins/quranpedia`](plugins/quranpedia) adds **الموسوعة القرآنية** (v3 / 0.1.2): three paginated whole-surah feeds, a reciter directory, Arabic search, and complete or partial playlists from the live Quranpedia reciters API. Related offers the same surah by other reciters. Signed update: `build/testing/quranpedia-v3/index.json`. No dump is bundled; ayah playback is not included.

## DrosQ8: native candidate

[`plugins/drosq8`](plugins/drosq8) adds **دروس الكويت** (v2 / 0.1.1): a paginated official lesson category, nested audio directories, direct-recording playlists, site search, MP3 playback and the official site wordmark. Signed local catalog: `build/testing/drosq8-v2/index.json`.

## Saleh Al Sheikh: native candidate

[`plugins/salehaf`](plugins/salehaf) adds **صالح آل الشيخ** (v1 / 0.1.0): lecture, sermon and recorded-fatwa feeds, Arabic title search and direct MP3 playback. The official site logo is included. Signed local catalog: `build/testing/salehaf-v1/index.json`.

## Al-Khudheir: native candidate

[`plugins/shkhudheir`](plugins/shkhudheir) adds **عبد الكريم الخضير** (v2 / 0.1.1): three series feeds, a pinnable series directory, searchable playlists, and playback from lesson and recorded-fatwa links. The official site icon is included. Signed local update: `build/testing/shkhudheir-v2/index.json`.

## Toolchain and SDK

Normal development is **standalone**: no app source checkout is required. Java 21 and Gradle are managed by mise; you also need a compatible `wizestream-plugin-api.jar`. Packaging also needs Android SDK platform `android-37.0` (`android.jar`). The plugin build does not use AGP or the NDK.

```sh
mise trust
mise install java gradle
```

`mise.toml` pins **`java = "openjdk-21.0.2"`** and **`gradle = "9.5.1"`**. `mise.lock` records their Linux x64 downloads/checksums. Normal tasks use this standalone Gradle installation, not the app's wrapper. No separate repository wrapper, Node, or pnpm is needed.

### Provide the SDK JAR

Obtain the exported SDK JAR for the host you target. Point to it using environment variables, or put these machine-specific values in ignored `mise.local.toml`:

```toml
[env]
PLUGIN_SDK_JAR = "/absolute/path/to/wizestream-plugin-api.jar"
ANDROID_HOME = "/absolute/path/to/android-sdk"
```

Alternatively, place the JAR at **`.sdk/wizestream-plugin-api.jar`** (ignored by Git). This is the default when neither `PLUGIN_SDK_JAR` nor `-PpluginSdkJar` is supplied. For direct Gradle commands, use `mise exec -- gradle -PpluginSdkJar=/absolute/path/...`. SDK/key paths are resolved from the repository root, not individual provider modules. Root `local.properties` containing `sdk.dir=/absolute/path/to/android-sdk` is also supported for packaging.

Kotlin 2.3.21 and host-library versions remain pinned in Gradle. D8 **9.2.41** is a build-only Maven dependency: Build Tools 36.1.0's bundled D8 cannot properly read Kotlin 2.3 metadata. The native DEX compiler profile remains API **23**, with NIO desugaring **2.1.5**; the plugin installation minimum remains API **24**. Build Tools and the NDK are not needed for ordinary plugin builds.

### Optional: export or refresh the pinned SDK

The SDK baseline is upstream **WizeStream v1.56.0**, commit **`f219fa1880997de913b534dd59ba39a07d4c56e2`**, recorded in `SDK_COMMIT`. To build it locally, use a clean checkout of that exact commit:

```sh
export ANDROID_HOME=/absolute/path/to/android-sdk
git clone --depth 1 --branch v1.56.0 https://github.com/wizdom13/WizeStream.git build/sdk-source
git -C build/sdk-source checkout --detach "$(< SDK_COMMIT)"
mise run sdk
```

This optional export uses the upstream wrapper and Build Tools `36.1.0`, with accepted Android SDK licenses. It checks the source commit and clean working tree, disables automatic source formatting, exports the JAR, verifies `SDK.sha256`, and atomically replaces `.sdk/wizestream-plugin-api.jar`. A failed build, dirty checkout, or checksum mismatch leaves an existing SDK untouched. `WIZESTREAM_DIR=/absolute/path/to/pinned/checkout` can select another clean checkout of the same commit; mutable sibling app source is no longer the default.

Ordinary plugin builds/tests remain standalone and never implicitly check out or build the app. CI performs this export only on an SDK-cache miss. Device testing requires a compatible app APK, not its source. The declared minimum host is **WizeStream 1.56.0**, aligned with the pinned SDK source. Although the clean export matches the previous SDK bytes, earlier hosts are not advertised without runtime acceptance testing. The manifest-only minimum-host change produces a new signed package digest; the previous phone smoke receipt does not validate that new candidate.

## Test and build

```sh
mise run check                    # build-logic tests, then offline provider tests
mise run test -- quranicaudio      # offline provider tests only
mise run test-live -- quranicaudio # explicitly contacts QuranicAudio and a small media range
mise run test -- faqieh           # routing, video shortcuts, topic feeds and cached-audio transcript tracks
mise run test-live -- faqieh      # public API, cached-audio range, and one SRT export
mise run test-build               # all providers plus a fixture; native packaging/signing/catalog test
mise run build -- quranicaudio    # unsigned .ppp
mise run build-all                # every implemented provider
mise run prepare-upgrade-test     # disposable signed upgrade cases; fresh emulator only
mise run verify-repo              # verify existing build/repo artifacts and pinned publisher
```

Unsigned output:

```text
plugins/quranicaudio/build/plugin/quranicaudio-2.ppp
```

The archive contains the manifest, plugin classes/resources, license notices, and `classes.dex`, but no host-provided libraries. It is not independently installable on a released host without a matching signed catalog entry.

Offline tests cover URL boundaries, JSON parsing, all five feeds and their independent pagination (including availability changes and cache eviction between pages), search/filter modes, channels/tabs, full and partial playlists, continuation serialization, cache/profile isolation, metadata failures/retries, and playback during a pending metadata request. Build-logic tests sign two temporary fixture packages, aggregate their catalog, remove stale staging artifacts, and reject invalid manifests, duplicate identities, tampering, and mismatched signing keys. `mise run test-build` additionally exercises the actual Gradle tasks with every included provider plus a duplicate fixture in a temporary workspace, including D8, persistent test-key reuse, and stale catalog cleanup; it needs the exported SDK and Android platform. These fixture packages/keys are not published.

## Signing and installation

Choose your permanent publisher identity **before** making packages available to users:

```sh
mise run generate-key # once; creates .keys/signing-key.pk8 and .keys/public-key.der
mise run repo         # checks, packages, signs, verifies, and stages the complete catalog
```

Back up that pair securely. Key generation reuses complete pairs and refuses to replace incomplete ones. Keys are ignored by Git and never generated by ordinary tests/builds. To keep them externally, supply both `-PpluginSigningKey=/private/key.pk8` and `-PpluginPublicKey=/private/public.der` to Gradle's `generateSigningKey` / `repositoryIndex` tasks.

Generated publication directory:

```text
build/repo/index.json
build/repo/quranicaudio-1.ppp
```

The release workflow uploads the catalog and **all** referenced packages together as assets in one GitHub release. Package links in the catalog are relative. Share the direct JSON URL, not a GitHub HTML page. In WizeStream, enable plugins, add the repository, install QuranicAudio, and restart the app. Automated build/signature checks do not establish Android runtime compatibility; the actual device coverage is recorded in `RELEASE_CHECKLIST.md`.

QuranicAudio version `1 / 0.1.0` is published in the `v0.1.0` catalog; never replace its released bytes. If replacing an earlier unpublished private-v1 build, uninstall the installed plugin, restart, install the released package with its matching `index.json`, and restart again; same-version in-place updates are rejected. If you pinned a custom `root` home tab, replace it with `Featured` in the host's home-tab settings. Existing channel/playlist URLs and the signing identity are unchanged.

Published updates must keep the plugin ID and publisher pair and increase the provider manifest's `versionCode`. Uninstalling does not clear the publisher-key pin; disposable development keys are not a safe identity for packages users will later update. Never modify an archive after signing. A combined catalog must retain unchanged providers and their packages when publishing an update to another provider.

## Multiple plugins, one release catalog

Each provider owns its permanent `pluginId`, `versionCode`, and `.ppp` package. GitHub release tags identify a **catalog snapshot**, not a shared version for every plugin. For example, once MP3Quran exists:

| Catalog release | QuranicAudio asset | MP3Quran asset |
| --- | --- | --- |
| `v0.2.0` | `quranicaudio-1.ppp` | `mp3quran-1.ppp` |
| `v0.2.1` (MP3Quran update) | Identical `quranicaudio-1.ppp` | `mp3quran-2.ppp` |

Both releases also contain an `index.json` listing **all** providers and their relative package filenames, versions, hashes, signatures, and publisher keys. Always include unchanged providers' exact packages in the new snapshot. The continuity verifier rejects changed bytes under an unchanged version, publisher changes, and accidentally removed providers.

Add this single repository URL in WizeStream:

```text
https://github.com/yshalsager/WizeStream-plugins/releases/latest/download/index.json
```

The app reads the catalog, not the Git source directories. It lists the plugins independently and uses each `pluginId`/`versionCode` to find updates; users can install any subset. In the example, only MP3Quran has a new version. Relative package links resolve under the same GitHub release download path. The release workflow publishes complete stable catalogs and marks them **Latest** so this URL follows the newest snapshot. The repository is public, and the catalog and package have been verified to download without authentication. Automation never changes repository visibility.

## CI and automated releases

GitHub Actions runs offline checks, real native packaging/signing integration, unsigned builds, and disposable upgrade-package generation. On a cache miss it checks out upstream `wizdom13/WizeStream` at the exact **`SDK_COMMIT`**, exports the SDK, and caches only the JAR. Both cache hits and fresh exports must match **`SDK.sha256`**. No SDK hosting, URL variable, or publisher secret is needed for ordinary CI; PR jobs never receive publisher keys. Cache keys include the source pin, expected checksum, toolchain lock/configuration, and export script. Seven offline export-guard tests and eight release-publisher guard tests run in CI.

The existing signing pair is configured in the ref-restricted `release-signing` environment, with the owner's approval. To publish the next catalog, push an unused **`vX.Y.Z` tag** from a commit already on the default branch:

```sh
git tag -a v0.1.1 -m 'Update plugin catalog'
git push origin v0.1.1
```

The **Release plugins** workflow automatically:

1. Checks the tag's default-branch ancestry, runs offline/native packaging checks, and builds all providers.
2. Signs with the existing protected publisher identity in a job with read-only repository access. No replacement key is generated.
3. Passes the exact checksummed catalog to a separate publishing job by immutable Actions artifact ID. That job verifies signatures, the pinned public key, and continuity against the previous published catalog, without rebuilding or re-signing packages. The first release is detected automatically; API/download failures stop publication.
4. Checks that the tag still identifies the built commit, uploads `index.json`, **all** `.ppp` files, `SHA256SUMS`, `SOURCE_COMMIT`, `SDK.sha256`, and `SDK_COMMIT`, and publishes the release as **Latest**. GitHub CLI stages uploads in a draft and publishes only after all assets upload successfully. Existing published releases are never overwritten.

There is no manual artifact download, release creation, or promotion step. The workflow also accepts an existing tag through **Run workflow** on the default branch; this publishes automatically too. A tag labels the whole catalog, not each provider's manifest version. Increase each changed provider's `versionCode` before tagging; unchanged providers must reproduce their published bytes exactly.

**One-time owner setup and device-coverage record:** [`RELEASE_CHECKLIST.md`](RELEASE_CHECKLIST.md). Additional emulator/device checks are not automated or claimed as passed. Upgrade catalogs under `build/qa/upgrade` use disposable keys and are not suitable for an existing production install.

## Adding the next provider

1. Add its directory under `plugins/`, including source, `plugin.json`, and fixture tests.
2. Apply `plugins { id("wizestream-plugin") }` in its module build file.
3. Include/map its module in `settings.gradle.kts` as QuranicAudio does. Root checks/packages/catalog tasks discover included subprojects automatically.
4. Choose a permanent ID/name, preserve the host-provided service ID, and advertise only implemented capabilities.
5. Include the official service icon, adapted for host tinting, and verify it is in the first test package.
6. Run its tests and package checks. Extract shared Kotlin source only when a second provider actually needs it; no shared runtime module is installed separately.

## License

Provider ports are **AGPL-3.0-only** (`LICENSE`); adapted packaging/build logic retains **GPL-3.0-or-later** notices (`LICENSES/`). See [`NOTICE.md`](NOTICE.md) for upstream revisions, attribution, and corresponding-source requirements. Preserve both sets of notices rather than relabeling the translated provider code as GPL-only.
