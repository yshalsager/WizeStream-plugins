# Sunnah Wadeha · السنة الواضحة

Independent native provider, **3 / 0.1.2**, for WizeStream **1.56.0+**, Android **API 24+**. Archived audio only; **unpublished and not device-tested**. No host changes, additional plugin, login, API key or new runtime dependency.

## Features

- **Seven main feeds:** Recent, العقيدة، الحديث، التفسير، الفقه، السيرة، الرقائق والزهد. Topic feeds use the real series category IDs, not keyword searches. Recent retains uncategorised series. Add entries in the host's home-tab/feed settings; installing does not automatically add seven tabs.
- **Audio / Series** title search using the site's Payload `contains` query. Server diacritic-insensitive/full-text search is not promised. Suggestions are a small offline category list.
- Site channel **السنة الواضحة** with **Tracks / Playlists** tabs, and a **تصفح شروح الكتب** directory at `https://sunnahwadeha.com/series`, available in series search and Related. Follow/pin it as a **Channel** home tab; keep the host's Playlists channel tab enabled. Recording-only feed pickers cannot contain playlist cards.
- Public series playlists in **`order,id` ascending lesson order**, not reverse upload order. Main recording lists use `-createdAt,-id`; series listings use `-updatedAt,-id`.
- Direct **Ogg/Opus, MP3 and M4A** audio using the API's actual MIME type and exact percent-encoded CDN URL. M4A (`audio/x-m4a`) occurs inside otherwise Ogg/MP3 series and must not disappear from their playlists.
- Lesson outlines/descriptions converted from Lexical rich text into readable plain text, covers when expanded, a public series source link, and cached-only same-series related lessons plus series/directory shortcuts.

## Eligibility and limitations

Every API query applies public-series scope; lesson queries also exclude hidden lessons and filter `visibleFrom` through a server-side null-or-date condition. Returned rows are checked locally too. Cold detail requests use a **fresh public-filtered ID lookup** rather than trusting a cached card or requesting an unrestricted record by ID. Playback can therefore refuse a previously listed item if its availability changes.

The raw API's total was 998 lessons at research time; public scope matched 941, and excluding one hidden lesson left 940. The one hidden lesson is in a public series; these counts do not mean 58 hidden series. Counts are observations, not constants, and not a promise that every record has a supported direct audio file.

Recording durations are absent from the inspected API; they remain **unknown**, not zero. Playlist/card counts also remain unknown because API record totals can include omitted unsupported/invalid media. The SDK's playlist extractor has no description field; lesson descriptions retain available lesson outlines and the series title/source.

**No live broadcasting:** the website currently uses WebRTC/WHEP for live audio, and no active stock-host-compatible HLS/DASH source has been verified. There is no stub Live feed, hidden browser player, YouTube substitution or WebRTC bridge.

**No timed transcripts:** the API samples provide outlines, not timed speech text. Book PDFs, descriptions and authors are not converted into fake subtitles or lecturer identities. The uploader is the site, not the explained book's author. Accounts, institute/private material, questions/fatwas, progress, PDFs and standalone book audio are outside this first port.

## URLs and paging

- `sunnahwadeha://lesson/{id}` is the canonical exact-lesson identity. `/api/lessons/{id}` links are accepted and resolved through the same public-only queries.
- `/series/{id}` and `sunnahwadeha://series/{id}` open playlists.
- The site root / `sunnahwadeha://root` open the site channel; `/series` opens the series directory.
- Exact-lesson **external browser sharing is limited**: no friendly lesson permalink was verified. Canonical/original URLs keep the lesson ID instead of incorrectly reopening only the series; the public series URL appears in the description.

Lists use server pages of 20, with owner-bound serializable continuations preserving query, filters, ordering and the initial visibility cutoff. New list requests use a minute-rounded cutoff, so newly scheduled material can take up to a minute to appear. Detail lookups use current time. As with ordinary offset-based APIs, concurrent additions can move page boundaries; no snapshot-consistency guarantee is advertised.

Sparse pages skip unsupported rows. Browse/playlist requests scan at most five raw pages and retain the real continuation if still empty. Search fills through empty raw pages before returning because the pinned SDK otherwise drops later results; it scans at most 100 raw pages per call and reports a clear error asking for a narrower query if that limit is reached, never a successful false end.

The service-local **16-response, five-minute LRU cache** holds only list metadata, not media or user data. No cache lock is held during network requests. There is no persisted active-live or login state. API responses use the host's streaming downloader, a 30-second deadline per API request, a 4 MiB byte limit and guaranteed response closure. HTTP errors remain errors; 429 uses numeric Retry-After or a 60-second fallback (the host can hide its headers). Cached responses can still be used during cooldown.

## Validation and packaging

```sh
mise run test -- sunnahwadeha
mise run test-live -- sunnahwadeha
ANDROID_HOME=/path/to/android-sdk mise run build -- sunnahwadeha
```

Synthetic offline fixtures cover strict routing, no-network feed registration, public/hidden/future checks even when the server ignores them, title search, typed directory tabs, playlist order, owner-bound continuations, sparse-page handling, rich text and bounds, exact audio formats/URLs, unknown metadata, SDK serialization, fresh revocation checks, response closure/limits, TTL/LRU isolation, cooldown/retry and concurrent audio during a pending metadata request.

The opt-in live test checks all seven feeds, next-page browsing, both search modes, the full public series 93 playlist, fresh details and **128-byte ranges** from one Ogg/Opus, MP3 and M4A recording. It does not test Android decoding, seeking, background/car playback, feed pinning/restoration, or live broadcasting.

Package: `plugins/sunnahwadeha/build/plugin/sunnahwadeha-3.ppp` from repository root. Version 3 adds Arabic content labels while retaining old IDs/URLs; current combined local test catalog: `build/testing/arabic-entries/index.json`. The earlier icon-only v2 catalog is preserved at `build/testing/sunnahwadeha-v2/index.json`. Version 2 corrects the placeholder icon and can update the earlier same-publisher v1; restart after updating to reload the service icon. The previously supplied v1 candidate is preserved. Local signing uses the existing publisher pair; signing does not publish or install. Keep the matching signed catalog alongside the package. The publisher, host/SDK and shared packaged notices are unchanged; changed providers have independently incremented versions.

## Rights

See packaged [`SUNNAHWADEHA_NOTICE.txt`](src/main/resources/SUNNAHWADEHA_NOTICE.txt). Provider code follows the existing AGPL porting policy and preserves the Grayjay source revision. The icon is the official calligraphy/ornament adapted to transparent monochrome for host tinting; unchanged source and regeneration instructions are under [`artwork/`](artwork/). Artwork belongs to its rights holders, not the provider's AGPL code license; redistribution/branding permission remains unreviewed. Public API/CDN access does not establish recording, cover or branding rights. Clarify permissions and device-test the exact signed candidate before any public combined-catalog release.
