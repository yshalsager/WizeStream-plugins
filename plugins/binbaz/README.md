# Bin Baz — native audio provider

Independent `binbaz` plugin **2 / 0.1.1**, using the official public website and
search API. WizeStream **1.56.0+**, native API 2.0, Android **7/API 24+**. No host
changes, browser/JavaScript runtime or added runtime dependencies; HTML is parsed
with the host's Jsoup and JSON with its nanojson.

## Included

- Five Arabic main feeds: **نور على الدرب، فتاوى الدروس، فتاوى الجامع الكبير،
  شروح الكتب، دروس ومحاضرات**. All five paginate. The latter two lazily traverse
  the actual series directory and its recording pages instead of stopping at three
  samples. Directory/playlist types remain genuine; these recording feeds do not
  claim upstream recency. Old **— مختارات** IDs and feed URLs remain accepted.
- Five pinnable section channels through **تصفح أقسام الموقع**, available in
  section search and recording Related items. Follow and pin as a Channel home tab.
  Fatwa sections expose Tracks; book/lecture directories expose Playlists.
- Genuine server-paginated series playlists in upstream order. Neither a directory
  nor its first page is presented as a complete recording playlist. Counts remain
  unknown while initial playlist pagination continues; no duration/date is invented.
- Working keyword searches for **الفتاوى، الصوتيات، السلاسل**, using the public
  `/api/search` endpoint and its configured page size. **الأقسام** is explicitly a
  local section-title search. Queries shorter than two characters do not contact
  the search API. Empty searches provide browsing instead of fabricated hits; empty audio search
  now paginates both audio sections rather than returning three book samples.
- Official MP3 playback and readable official Arabic question/answer or lesson
  text where present. File ingestion dates are not recording dates; plain text is
  not a timed transcript. Direct official media can reopen without metadata I/O.

## Identity and pagination

Public full-title URLs normalize to explicit stable reference routes:
`https://binbaz.org.sa/byreference/fatwas/{reference}`,
`.../byreference/audios/{reference}`, `.../byreference/audios/series/{reference}`.
The search API's internal `id` is **not** its public `reference`; the implementation
uses the latter, as the website's own JavaScript does. Bare `/fatwas/{number}`
URLs are deliberately unclaimed because an observed legacy redirect resolved a
different recording. Do not remove the title and use that ambiguous route.

Reference redirects also drop `?page=2`. Serialized continuations therefore retain
the full canonical next-page URL while validating its section/series identity and
page parameters. New extractors can restore a continuation without a slug cache.
Cross-query/mode/owner cursors and foreign URLs are rejected. Duplicate recording
keys are retained through serialization to suppress repeated page boundaries.
Up to five empty/unsupported-only pages are scanned before an explicit error,
avoiding silent SDK truncation; history is capped at 20,000 keys. Catalog changes
mid-browse can still cause omissions upstream; the plugin cannot repair those.

The two series-based feeds use an owner-bound serializable task queue, with visited
series and recording IDs retained across cold reloads. Full canonical continuation
URLs are preserved for both directory and recording pages. They fill across short
collections without slicing off fetched overflow rows. Each call permits twelve
metadata requests, at most 1,024 pending tasks, 4,096 visited collections and 20,000
recording keys; cursor JSON is capped at 128 KiB and estimated combined cursor payload at
768 KiB. Exhausted bounds raise an explicit error and suggest a smaller series.

Site metadata uses closed streaming reads capped at four MiB and a requested
30-second timeout, sixteen cached responses for five minutes per service, no
network under cache locks, and a bounded 429 cooldown. Recording details are fresh;
search and ordinary browsing do not resolve every card's audio in advance. Static
picker section IDs/labels are a reviewed snapshot, not an automatic taxonomy crawl.

## Explicit limits

The known text-only **مجموع الفتاوى** collection is not a recording feed. General
fatwa search can still return text-only pages: opening one reports that no supported
MP3 exists, rather than producing fake audio. There is no standalone article/PDF
reader, video/YouTube handoff, live broadcast, chapter timing or generated subtitle.
No external installation, account, API credential or host modification is needed.

## Validation and release

```sh
nice -n 10 mise exec -- gradle --max-workers=2 :binbaz:test
nice -n 10 mise exec -- gradle --max-workers=2 :binbaz:liveTest
ANDROID_HOME=/path/to/sdk nice -n 10 mise exec -- gradle --max-workers=2 :binbaz:repositoryEntry
```

Synthetic offline tests exercise reference-vs-ID handling, legacy-route rejection,
missing title tags in the actual collection template, both fatwa/audio article
classes, escaped data-files, text-only errors, true page sizes, saved canonical
continuations, sparse/duplicate pages, URL boundaries, SDK StreamInfo, body bounds,
closure, cache TTL/LRU/cooldown and concurrent cached access. The opt-in official
live check samples all five feeds, series pages, three search types, descriptions,
and 128 bytes from two MP3s. It is not Android decode/seek/pinning acceptance.

Version2 adds five feed regression tests covering full cold traversal, directory
and series boundaries, overflow, cross-series duplicates, old/new picker IDs,
malformed/foreign cursors and finite sparse-page limits. The expanded official
live check also follows both upgraded feeds through a cold continuation.

Validation passed: **23 offline provider/shared tests**, the expanded official
live check, root check (**268 tests across ten providers**), native DEX/signing/catalog integration
and signed-catalog verification. Read-only review is clean. SHA-256 checks confirmed
all 57 earlier package files remain unchanged across both provider updates.

Signed update: `build/testing/binbaz-v2/index.json`, with `binbaz-2.ppp` alongside
it. Supplied v1 and earlier catalogs/packages remain preserved, with the original
publisher. Refresh/restart after updating to clear cached sample feeds.

The official calligraphy icon, unchanged source and reproducible monochrome
conversion are under `artwork/`. Artwork, recordings, text and integration rights
remain public-release gates. Not affiliated with or endorsed by the official site.
No push/publication/installation or developer-device operation is performed.
