# كنوز العلم — Kalelm native provider

Native `kalelm` plugin **1 / 0.1.0**, displayed as **كنوز العلم**. WizeStream
**1.56.0+**, native API 2.0, Android **7/API 24+**. No host changes, browser bridge
or new runtime dependency.

## Official migration and scope

DrosUAE's own homepage announces that it has moved to **كنوز العلم** at
<https://kalelm.com>, with new content published exclusively there. The implementation
uses the successor's actual public WordPress API rather than presenting the old
2025 archive as current content. The new plugin/module/package identity is `kalelm`;
this is its first native version, not a rename of an already distributed native ID.

Six Arabic feeds:

- **الدروس العلمية، المقاطع، المحاضرات العامة، الخطب**: current Arabic content from Kalelm.
- **القرآن الكريم — أرشيف دروس الإمارات** and **المنظومات العلمية — أرشيف دروس الإمارات**:
  explicitly archived content still exposed by the old site's API. The successor
  does not expose those two post types; they are not silently replaced or called new.

Root sections remain native channel directories, not fabricated giant playlists.
Current **المشايخ والتصنيفات** and **السلاسل العلمية** directories preserve taxonomy
parents/children with cold metadata lookups. Taxonomy group labels are not assumed
to be individual speakers. Follow a directory or term and pin it as a Channel home
tab. Keep the host's Channels/Tracks/Playlists tabs enabled.

Actual nonempty `lesson-category` collections have native playlists; broad content
sections and zero-direct-count folders do not. Playlist queries use ascending post
ID, not a guessed lesson-number order. WordPress taxonomy queries can include
child terms; these are the site's real collection query results, not a claim of
strictly direct-only membership. Raw term/post counts are not playable counts.

## Search, identity and playback

Audio search supports all six sections or a selected section. Cross-section results
advance sequentially through each section's server pages, not an invented globally
chronological merge. Speaker/series search uses their real public taxonomies; the
section selector is explicitly labelled as applying to audio only. Default current
catalogs request Arabic; foreign-language public routes are not claimed in this
initial version. Original recording titles and actual speaker metadata are retained.

Stable URLs: `kalelm://content/{current|archive}/{post-type}/{id}`,
`kalelm://section/{current|archive}/{post-type}`, `kalelm://term/{taxonomy}/{id}`,
`kalelm://directory/{taxonomy}`, and `kalelm://playlist/{series-term-id}`.
The two sites' numeric IDs are never assumed interchangeable. Public Arabic post
slugs resolve against their original host, then reopen by canonical numeric ID;
old DrosUAE links retain the archive namespace even for migrated post types. Public
speaker/series slugs resolve verified current taxonomy metadata.

MP3 values come from the successor's `acf.wpcf-upload-mp3` or the archive's original
top-level field. Encoded ampersands/spaces and official CDN hosts are preserved.
Captured legacy `http://files.kalelm.com/Download/...` values use the same path over
HTTPS: two actual corresponding files returned HTTP 206 with 128 bytes sampled;
a third was 404 on both protocols. This upgrades only the verified successor CDN,
not arbitrary hosts, and does not invent replacement files. Direct official MP3s
can reopen without metadata I/O, but a raw file cannot identify
its post or speaker. Fresh detail lookups require published status and reject the
protected-content flag when provided. No login, private endpoint or credential is
used. Available official text is sanitized; missing descriptions, durations,
recording dates, language metadata, ayah chapters and timed captions are not invented.
No video/YouTube/PDF reader is included.

## Pagination and network bounds

`X-WP-TotalPages` controls continuation **before** unsupported records are filtered.
A page with 19 supported rows out of 20 does not truncate the remaining catalog.
Serializable cursors retain their exact query/filter/owner, section index, raw page
and deduplication history. Up to twelve empty/unsupported-only pages are scanned per
call (enough for six empty sections), then an explicit error avoids SDK truncation.
History is capped at 20,000 keys; select a section/narrow a query beyond that. Catalog
changes mid-browse can still cause upstream omissions.

API responses are streamed, closed and capped at four MiB with a requested 30-second
host timeout. Sixteen successful responses are cached for five minutes per service;
no network occurs under cache locks. Origins have separate rate-limit/challenge
cooldowns. No per-card detail downloads, broad crawl, cookie challenge solver,
proxy workaround or speculative replacement stream is used.

## Validation and current blocker

```sh
nice -n 10 mise exec -- gradle --max-workers=2 :kalelm:test
nice -n 10 mise exec -- gradle --max-workers=2 :kalelm:liveTest
ANDROID_HOME=/path/to/sdk nice -n 10 mise exec -- gradle --max-workers=2 :kalelm:pluginPackage
```

Offline fixtures cover both actual schemas, migrated IDs, Arabic selection,
protected/unpublished/unsupported records, raw header pagination, complete
cross-section search, sparse and duplicate pages, hierarchy, real playlists,
canonical slug restoration, SDK StreamInfo, streaming bounds/closure, cache
TTL/LRU, independent cooldowns and concurrent cache hits.

Research successfully fetched official current/archive metadata and sampled 128
bytes with HTTP 206 from current Kalelm MP3s and archived Quran/poetry MP3s. A sampled
old lesson file returned 404; no replacement was guessed. File existence is not
probed for every card, so a valid metadata URL may still fail at the player.

**The Java opt-in live check has not passed:** initial current API requests returned
HTTP **521**, while the archive returned a Cloudflare **403 challenge**. A later
paired comparison used identical URLs/explicit headers and simultaneous starts:
both Python and Java received byte-identical current API JSON with HTTP200, while
the archive returned 200 to Python and 403/challenge to Java. HTTP/1.1 versus HTTP/2
and other client defaults differed; no causal claim or Android failure is established.
No challenge bypass or host transport change was attempted.

At the owner's request, the signed **six-feed device candidate** is available at
`build/testing/kalelm-v1/index.json`, with `kalelm-1.ppp` alongside it and the existing
pinned publisher retained. Signing and signed-catalog verification passed; neither
archive feed was removed. The owner subsequently tested this candidate and reported
**"tested, all works"**. All six feeds are retained; the desktop Java challenge is
not evidence of an Android failure. Device model, Android/WizeStream versions and
individually enumerated checks were not recorded. `DEVICE_TEST.md` preserves that
distinction; no developer-side device installation or operation was performed.

Final offline validation passed: **22 provider/shared tests**, root check covering
**250 provider tests** across ten modules, nine build-logic unit tests, native DEX
packaging, and disposable all-provider mock signing/catalog integration. Final
read-only review is clean after the captured legacy-HTTP media fix. All 54 pre-existing
package output hashes were unchanged during device-candidate preparation. The package
at `plugins/kalelm/build/plugin/kalelm-1.ppp` must be paired with its matching signed
catalog; do not treat a standalone .ppp as an independently installable artifact.

Official successor artwork, unchanged source and reproducible monochrome conversion
are under `artwork/`. Artwork, recordings, text and integration rights remain public
release gates. No affiliation/endorsement or redistribution permission is claimed.
