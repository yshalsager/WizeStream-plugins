# Ibn Uthaymeen — native audio provider

Independent `binothaimeen` plugin, version **1 / 0.1.0**, using the public official
website APIs. WizeStream **1.56.0+**, native API 2.0, Android **7/API 24+**. No host
changes, browser/JavaScript bridge or new runtime dependency.

## Included

- Four Arabic recording feeds: **مختارات**, **المرأة**, **المحاضرات**, **الخطب**.
  المختارات samples the first supported recording in each of the latter three
  collections; it does not claim to be an upstream editorial/recent feed.
- Arabic audio title search via the site's JSON POST endpoint. Separate explicitly
  named **الأقسام الرئيسية** / **قوائم الأقسام الرئيسية** searches filter the root
  directory, not every descendant. **تصفح الأقسام** shortcuts open the full hierarchy.
- Six current root folders, their paginated subfolders, and cold nested-section
  detail lookups. Follow a folder/directory and pin it through the host's Channel
  home-tab picker. Keep its native Channels/Tracks/Playlists tabs enabled.
- Native playlists only for actual direct-recording collections. Parent folders
  do not become fabricated flattened playlists. Tracks and child folders retain
  their own types and upstream order; no eager recursive traversal.
- Official direct MP3 playback and permitted official Arabic Q&A text as plain
  description. No guessed duration, recording/publication date or timed transcript.
  Import dates, zero estimated minutes and `objective.size` are not audio metadata.
- Stable UUID recording identities independent of the folder where they appear.
  Duplicate page-boundary recordings are removed, without changing server page
  advancement. Continuations preserve UUID history through SDK serialization.

## URLs and bounds

Canonical internal URLs: `binothaimeen://audio/{UUID}`,
`binothaimeen://section/{UUID}`, `binothaimeen://playlist/section/{UUID}`.
The official home URL is the browsable directory. Official HTTPS SPA lesson,
section-details and collection routes normalize to those UUID identities; title
segments are cosmetic. Mapping was checked against the official frontend's route
and navigation definitions. `CategoryTree=true` does not change recording identity;
folder links carrying that flag are a separate taxonomy and remain unclaimed.
Direct official `https://sounds.binothaimeen.net/storage/...mp3` links play without
an API request; a raw file alone cannot identify its lesson UUID or Q&A text.
Canonical internal URLs are plugin navigation, not promised external web permalinks.

API JSON is streamed, closed and capped at four MiB. GETs request a 30-second
host timeout; search POST uses the pinned host's normal timeout (its streaming POST
API has no request-timeout overload). Sixteen responses are cached for five minutes
per service, with no I/O while holding the cache lock. Playback details are fresh.
API and search have separate 429 cooldowns. There is no account/private endpoint,
parallel crawler, per-card detail request, fake total or extra subtitle request.

Up to five duplicate-only/unsupported-only pages are scanned per call, then an
explicit error prevents the SDK from silently truncating the list. At most 20,000
UUIDs are retained per continuation; larger lists require narrowing the query.
This removes observed duplicates, but cannot repair records skipped by upstream
pagination if the catalog changes mid-browse. Picker leaf UUIDs are a documented
offline snapshot; new or moved sections remain available through the live directory.

## Validation and release limits

```sh
nice -n 10 mise exec -- gradle --max-workers=2 :binothaimeen:test
nice -n 10 mise exec -- gradle --max-workers=2 :binothaimeen:liveTest
ANDROID_HOME=/path/to/sdk nice -n 10 mise exec -- gradle --max-workers=2 :binothaimeen:repositoryEntry
```

Synthetic offline tests cover hierarchy/types, canonical IDs, hostile URLs, POST
bodies, boundary and sparse pagination, saved continuations, SDK StreamInfo, text
visibility, cache TTL/LRU/concurrency, stream closure and body limits. The opt-in live
check requests a bounded sample of official sections, search, collection pages,
lesson details and 128 MP3 bytes. It is not Android playback acceptance.

Current validation: **16 offline provider/shared tests**, one official live check,
root check (**210 provider tests** across eight modules), nine build-logic unit
tests, and disposable all-provider DEX/signing/catalog integration passed. A final
read-only review was clean after the category-tree and search-envelope fixes.
The signed local candidate is `build/testing/binothaimeen-v1/index.json`, with
`binothaimeen-1.ppp` alongside it; signed catalog verification passed against the
existing pinned publisher. SHA-256 checks confirmed all 49 pre-existing packages
in the checked test/provider output locations were unchanged. Earlier signed
catalogs and published packages were not replaced.

Official book-mark artwork, unchanged source and reproducible monochrome conversion
are under `artwork/`. Recordings, text, integration and artwork permissions remain
public-release gates. Not affiliated with the website. No video, live broadcast,
PDF reading, timed transcript or guessed translation is provided.
