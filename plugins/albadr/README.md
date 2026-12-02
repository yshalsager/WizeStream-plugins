# AlBadr — البدر

Native provider **4 / 0.1.3**, WizeStream **1.56.0+**, Android **API 24+**. **Unpublished and not device-tested.** No host changes, additional runtime dependency, embedded browser or separately installed Mixlr plugin.

## Main entries and archive

The host home-feed picker offers six independent entries:

| Entry | Contents |
| --- | --- |
| المكتبة الصوتية (legacy Recent) | Paginated recordings across actual category collections and the bundled lecture/sermon collections, loaded lazily. Not a purported chronological latest feed. |
| جديد الدروس — مختارات الموقع | Genuine homepage previews: last available lesson on each home-advertised series page, retaining nonzero advertised offsets. |
| Selected | Home-page **محاضرات مختارة / خطب مختارة** recording links. |
| المحاضرات والكلمات | Paginated recordings across both official lecture/short-talk collections. |
| الخطب | Paginated recordings across all nine bundled sermon collections. |
| **البث المباشر** | Dedicated main entry for the current **public AlBadr Mixlr broadcast**, when on air. |

Add the desired entries through **home-tab settings → AlBadr**. Installing a plugin does not automatically alter the host's tabs. المكتبة الصوتية is the default. Both saved **Recent** and **جديد الدروس** IDs and the old `albadr://feed/Recent` URL open this upgraded library. Genuine homepage previews now have their own Latest entry. Archive/selection feeds do not inject an always-live Mixlr placeholder.

- Official archived MP3 playback, current lesson details and readable plain-text descriptions.
- Root channel **Tracks / Channels / Playlists**; categories have **Playlists**. Categories are collection directories, not flattened recording feeds requiring a full-library crawl.
- **تصفح التصنيفات / تصفح السلاسل** shortcuts in Related items and category/series search. Follow and pin as **Channel** home tabs; keep those tab types enabled.
- Native ordered series playlists follow the site's actual row order and `page` **item offsets**, not page-number guesses. All 20 returned search rows are retained (the older JS port truncated them to 12).
- **Audio** uses the site's GET search; **Series** searches the names of official category collections and special collections; **Categories** searches the bundled taxonomy. Series/category searches include an explicit browse shortcut. Audio search does not fetch every detail just to draw its result cards; opening a result resolves its MP3 and explicitly reports a missing/unsupported source.
- Homepage previews and selected links remain finite, as on the website. The default library, lecture and sermon feeds now paginate across real collections; they do not present parent folders as fabricated playlists. Open a recording's Related series playlist to browse its actual collection. Direct-opened lessons may not have a known parent series, so no complete-library lookup is attempted.
- No fabricated durations/dates/views or synchronized transcripts. Language is left unknown rather than incorrectly labelling the site's Indonesian content Arabic. Playlist counts stay unknown while another page exists; a one-page collection has its observed playable count.

## Native Mixlr live audio

The plugin resolves only AlBadr's fixed official public channel through `https://apicdn.mixlr.com/v3/channel_view/albadrnet`, verifying channel **771**, owner **6063850**, privacy and live flags. It uses a currently live **relationship-linked public broadcast**, not arbitrary included events or old `active=true` metadata. The current supported direct audio origin is `https://listen.mixlr.com/`; unrecognized origins are rejected for review instead of guessed.

The **البث المباشر** main entry returns one real live item when available. When no public broadcast exists it is empty, with an explicit offline extractor title; the stock host may show its standard empty-list UI. Opening the stable official `/streaming` link while offline reports **لا يوجد بث عام مباشر حالياً** and the schedule link. HTTP/JSON/schema failures remain errors rather than masquerading as offline. There is no fake active item or fallback recording.

Live details refresh metadata, expose native `AUDIO_LIVE_STREAM`, leave undeclared codec/length unknown and disable stream caching. No iframe/JavaScript executes. `/streaming` is the canonical live URL; `albadr://live/mixlr` is also recognized. This is AlBadr-only resolution, not a general Mixlr provider.

During implementation, **AlBadr was offline**, so its active broadcast was not playback-verified. A public **East London Mosque** stream and a later discovery-selected broadcast were independently resolved and tiny audio reads succeeded (**200 audio/mpeg**, 128 bytes, immediately closed). That proves the generic public Mixlr transport/schema path, **not an AlBadr on-air or Android playback receipt**. The opt-in live test uses at most three public discovery candidates and explicitly distinguishes its result from AlBadr's own status.

## HTML, networking and state

The template and repository convention already declare **Jsoup 1.22.2 `compileOnly`**. The plugin uses the host streaming downloader, then parses HTML with Jsoup. It does not use Jsoup's separate HTTP client or bundle replacement host libraries. A leading UTF-8 BOM is removed before string parsing: otherwise Jsoup can move the real head into the body and lose the title. Main-content selectors exclude repeated navigation/sidebar links; pager links must match the requested route/query and advance monotonically. Requests are reconstructed on the fixed origin, never fetched from an arbitrary continuation URL.

Responses are closed and bounded to **four MiB**, with 30-second per-request deadlines. Metadata HTML uses a **16-response / 10-minute service-local LRU**. Related/known-identity metadata is bounded to 128 lessons and 256 series names. No network is performed under a cache lock, no eager full-library recording crawl is done, and no catalog is persisted or shared across profile-created services. Mixlr live metadata is not cached; rate-limit cooldown is separated by site/Mixlr origin. Numeric Retry-After is respected; the hidden-header fallback is 60 seconds.

Archived sample MP3 requests with the exact pinned host browser-style User-Agent returned ranged **206 audio/mpeg** without cookies or Referer. Default Python User-Agent requests received 403. No authentication/challenge bypass or custom TLS handling is used; Android compatibility still needs acceptance testing.

Canonical lesson URLs are the real `/detail/{slug}` pages; series use `/sub/{id}` and categories `/category/{id}`. Bare/www and HTTP site aliases normalize to verified HTTPS. A series URL's empty `q` and numeric `page` may be accepted as the same official collection; opening its playlist starts from the beginning. An arbitrary filtered `q` URL is not falsely represented as that full collection.

Official `/download/esound/...mp3` URLs are accepted. If their **exact** association is already in this service's bounded lesson cache, resolution restores the lesson identity; otherwise a direct MP3 keeps its stable media identity and filename title. It does not guess the whole site's reverse mapping. Detail resolution refreshes the actual source URL; browser sharing uses real official pages/files rather than invented detail slugs.

Directory pages use serializable 24-item anchor continuations; a removed anchor reports that the list changed. Server audio search/series pages use validated offsets and no within-page truncation. These are not snapshot-consistency promises during upstream reorderings. To avoid the SDK silently discarding sparse search continuations, the plugin fills up to five empty server pages, then explicitly asks for a narrower query.

Recording-library continuations preserve the collection queue, visited collection IDs and seen lesson slugs across cold reloads. Duplicate collections and repeated recordings are suppressed; fetched overflow rows are returned, not discarded. Each call permits twelve metadata requests, 1,024 queued tasks, 4,096 visited collections and 20,000 lesson slugs. Cursor JSON is capped at 128 KiB and estimated combined cursor payload at 768 KiB. Bounds produce an explicit error instead of silently ending a sparse feed. Root Tracks uses the same full library; genuine category/series navigation and existing playlist offsets remain unchanged.

## Checks and local packaging

```sh
mise run test -- albadr
mise run test-live -- albadr
ANDROID_HOME=/path/to/android-sdk mise run build -- albadr
```

Synthetic tests cover URL/identity boundaries, actual row/media pairing, sidebar exclusion, BOM parsing, search and playlist paging/serialization, sparse-search limits, all feeds and the dedicated live entry, directory types, canonical/direct restoration, SDK info serialization, public/private/offline Mixlr relationship checks, unknown metadata, response bounds/closure, LRU/TTL/rate-limit isolation and playback during unrelated pending I/O.

Live tests inspect official categories, home/archive feeds, search and next page, a real series next page, details and a 128-byte MP3 range; AlBadr's live state is reported explicitly. A separate bounded public Mixlr discovery check samples real live audio without treating it as AlBadr verification.

Version4 adds six feed regression tests covering old English/Arabic IDs and factories, genuine homepage previews, complete cold library and section traversal, cross-series duplicates, overflow, root Tracks, hostile cursors and bounded empty pages. The official live check also follows the default, lecture and sermon feeds through cold continuations.

Validation passed: **26 offline provider/shared tests**, the expanded official-site archive/search/MP3 check including new feed continuations, the root check (**268 tests across ten providers**), native DEX/signing/catalog integration and signed-catalog verification. Read-only review is clean; all 57 earlier package files remain byte-identical across both provider updates. The unrelated public Mixlr-discovery test was not rerun for this archive-feed change.

Signed update: `build/testing/albadr-v4/index.json`, with `albadr-4.ppp` alongside it. Earlier v1/v2 catalogs and the combined Arabic catalog containing v3 remain preserved. The existing publisher is retained. Refresh/restart after updating to clear the old sample feed cache. No publication, installation, device operation or automatic host-tab modification is performed.

## Rights and remaining acceptance

See packaged [`ALBADR_NOTICE.txt`](src/main/resources/ALBADR_NOTICE.txt). Provider behavior adapts the existing AGPL AlBadr/Mixlr ports; Jsoup remains host-supplied. No real recordings, captured website fixtures, content thumbnails or player scripts are bundled. The service icon uses the original **البدر** calligraphy extracted from the official header wordmark, with its proportions preserved and shadow removed for monochrome host tinting. Unchanged source and regeneration instructions are under [`artwork/`](artwork/). Artwork belongs to its rights holders, not the provider's AGPL code license; redistribution/branding permission remains unreviewed. Review recording/artwork/integration terms before release; public availability is not blanket redistribution permission.

Still unverified: Android decoding/physical seeking/background/car behavior, pinning and saved-state restoration on a device, minified/minimum-host runtime, and **AlBadr's own active live broadcast**. No timed transcript source was found in the inspected lesson pages; none is fabricated.
