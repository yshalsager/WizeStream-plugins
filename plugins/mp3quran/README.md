# MP3Quran

Native provider **4 / 0.1.3**, WizeStream **1.56.0+**, Android **API 24+**. Implemented, **unpublished and not device-tested**. No host changes, browser bridge, YouTube dependency or new runtime library.

## Browse and playback

- **Six home feeds:** Radios (default), Recitations, Recent reads, Tafsir, Videos and Live TV. Add them through the host's home-feed picker; installation does not automatically add six tabs.
- **Recitations** now paginates every actually listed surah across all of each reciter's moshafs, including other riwayat and partial collections. It does not fabricate missing files or privilege one complete moshaf while hiding the others.
- **Recent reads** now paginates actual available surahs from recently updated API collections in their upstream collection order, not a purported latest individual-recording timeline. New collections remain limited to identities in the current core catalog until its refresh.
- **Audio, Radios, Live TV, Tafsir, Videos, Reciters and Playlists** search modes. Audio search lazily enumerates actual listed full-surah files; it is not ayah audio and never concatenates files.
- Search normalizes Arabic diacritics/tatweel and common letter variants. Surah, reciter, riwayah, video-type and tafsir-source selectors are provided where relevant. Optional choices populate from already-loaded catalogs without network work in filter getters; Videos/Playlists also include cached video-only reciters. Select a surah for an exact match; free-text numeric words can match other metadata too.
- Reciter channels expose **Tracks / Videos / Playlists**, including each real moshaf and its actual partial/full surah list. A video-only reciter can still open its real video channel even if absent from the audio catalog.
- **تصفح القراء / تصفح التفاسير / تصفح مجموعات الفيديو** directories appear in Related items; reciter/playlist search also exposes relevant browse shortcuts. Follow and pin as **Channel** home tabs. Keep Channels/Playlists tabs enabled; recording-only feeds never receive people or playlist cards.
- Native moshaf, tafsir-source and video-type playlists, with serializable paging. Moshaf counts use `surah_list`, not `surah_total`; opening any playlist resolves its actual item count. Tafsir chunks remain separate recordings instead of becoming one fake full-surah tafsir track.
- Direct MP3 recitations/tafsir, native direct MP4 videos, and live audio radio. Radio codec/language are left unknown when not declared; it is not a seekable cached MP3 download. Missing durations, dates and view counts are not fabricated.
- Related recitations start with the actual next/previous available surah, then the same surah in other moshafs; current identities are excluded. Other modes offer same-family recommendations.

Playlist discovery filters identify matching official collections; opening a playlist shows that collection, not a newly invented filtered playlist. A collection containing a selected reciter/surah can still contain other recordings.

### Live TV availability

The API lists two HLS channels. **Both advertised manifest URLs returned HTTP 404 during implementation validation.** They remain visible as API-listed channels; opening one checks its advertised manifest's response, exact header and minimal master/media URI structure, and reports an explicit upstream-unavailable error. The plugin does not invent an alternative URL or substitute YouTube.

The native HLS path is covered by fixtures and SDK serialization, not verified Android live playback. If the official API restores a valid source on the supported host, fresh resolution uses it; unexpected new media origins require review. The live test reports upstream TV unavailability explicitly, not as successful playback.

## Optional ayah transcript and chapters

**Load ayah text and chapters** defaults on in plugin settings. It applies only to a full-surah track whose moshaf is **Hafs (`rewaya_id=1`)** and whose exact HTTPS folder matches an MP3Quran timing read. Folder case/path and recording identity are not guessed from a reciter's name.

For a match, the plugin fetches the selected surah's timings and Arabic Simple text, validates chapter identity, and returns **inline WebVTT** plus SDK chapter starts. Repeated ayahs at different times are retained; opening timing rows can become a chapter but never fabricated Quran words. Malformed timings, missing text, duplicate verse IDs or a chapter mismatch do not create an invented cue.

Open **Transcript** in details to read/search/copy/tap-to-seek using the stock host. This is **not** text over the Listen/visualizer, background or car player: those host modes disable caption tracks. SDK chapter starts have whole-second precision; transcript cues retain milliseconds. Device rendering, chapter UI and seeking still need acceptance testing.

Non-Hafs recordings, unmatched folders, tafsir, videos and live streams receive no fabricated Quran transcript. Optional fetches share a five-second network budget (at most three seconds per request); cache parsing/conversion is local work. Text/timing failures leave audio playable and add an availability note. Disable the setting to avoid optional metadata requests entirely. Nothing is fetched per result card.

## Language, cache and URLs

**Catalog language** is a profile-bound string setting: `ar` (default), `eng`, `fr`, `ru`, `de`, `es`, `tr`, `cn`, `th`, `ur`, `bn`, `bs`, `ug`, `fa`, `tg`, `ml`, `tl`, `id`, `pt`, `ha`, `sw`. Whitespace/case are normalized; invalid codes use Arabic. These are upstream catalog codes, not a promise of a translated plugin UI. Arabic/English are live-checked; the other codes were not individually tested. Tafsir falls back to Arabic when the selected language returns a valid empty catalog; network errors do not masquerade as an empty translation.

Core reciters/surah/riwayah metadata is validated as a unit and persisted in bound profile preferences for **24 hours**, separately by language. A service holds one typed core snapshot; switching languages never returns the other language's catalog. Corrupt/expired saved data is refetched. An incomplete/failed refresh does not overwrite the last valid saved JSON.

Other metadata is fetched lazily through a **16-response service-local LRU** (five minutes; timing/text responses 24 hours). Stream resolution refreshes radio/TV/video/tafsir URLs. No cache lock is held during network I/O; no process-global/profile-crossing catalog is used. Catalog TTL is fixed rather than porting the old Grayjay cache dropdown; six native feeds replace its single home-mode dropdown.

All requests use the host's streaming downloader, bounded four-MiB reads, response closure and deadlines. Numeric Retry-After is respected; the hidden-header fallback is 60 seconds. Optional text-CDN cooldown is separate from MP3Quran API cooldown. No arbitrary continuation URL is followed.

Canonical URL families include:

```text
mp3quran://track/{reciter}/{moshaf}/{surah}
mp3quran://radio/{id}
mp3quran://live-tv/{id}
mp3quran://tafsir/{source}/{item}
mp3quran://video/{reciter}/{video}
mp3quran://reciter/{id}
mp3quran://playlist/moshaf/{reciter}/{moshaf}
mp3quran://playlist/tafsir/{source}
mp3quran://playlist/video-type/{type}
```

Public site roots and **exact catalog-advertised HTTPS direct media URLs** are accepted, with strict origin/path checks. Direct URLs resolve back to canonical IDs; an arbitrary file under an allowed domain is not automatically playable. Resolved redirect destinations not present in the API are not guessed as aliases. Individual public website reciter-slug pages have no verified local ID mapping and are not incorrectly treated as the root channel. Browser sharing of synthetic links is limited; real media URLs appear in the description.

Pages contain up to 24 actual items and a stable last-item anchor plus the original catalog language. Additions before the anchor wait for reopening the list; a removed anchor reports that the list changed rather than silently skipping items. This is not a snapshot-consistency promise for arbitrary upstream reorderings. Full track results are generated lazily; opening a page does not allocate all tens of thousands of cards.

## Validation and packaging

```sh
mise run test -- mp3quran
mise run test-live -- mp3quran
ANDROID_HOME=/path/to/android-sdk mise run build -- mp3quran
```

Synthetic fixtures cover all six feeds, URL boundaries, actual partial surahs, search/filter family intersections, directory types, all playlist families, video-only reciters, canonical/direct restoration, persistent profile/language state, anchor paging across insertion/serialization/language change, live types/HLS errors, inline text and SDK serialization, optional failure/non-Hafs safety, bounds/closure, LRU/TTL/cooldown and concurrent playback during unrelated metadata loading.

Live checks cover real catalogs/feeds, a moshaf next page, reciter search, tafsir/videos, matched Hafs text/chapters, Arabic/English metadata and tiny MP3/tafsir/MP4/radio reads. Radio ignores Range as a continuous stream; the test reads 128 bytes and closes it. API-listed TV failures are reported explicitly. These checks do **not** prove Android decoding, physical seeking, background/car behavior, pinning/restoration, or live TV playback.

Version4 adds regression tests for every moshaf/partial surah, complete cold feed traversal, language-preserving saved anchors and legacy sample anchors. Feed expansion remains lazy and adds no per-card requests or text/timing fetches. Old feed IDs/URLs, playlist identities and anchor format are unchanged.

Version4 validation passed: **26 offline provider/shared tests**, the dedicated expanded-feed live check (first/next pages from cold services), root check (**279 tests across ten providers**), native DEX/signing/catalog integration and signed-catalog verification. Read-only review is clean. All 61 earlier package files remain byte-identical across the two Quran-provider updates.

The broader legacy live check reached recitation/tafsir/video samples and text/timing successfully, but its API-listed `radio/1` desktop sample returned HTTP **500**. That broader run is **not** counted as passing, and does not establish an Android radio failure. No radio transport or substitute URL was changed for this feed task. Previously observed TV unavailability remains separate.

Signed update: `build/testing/mp3quran-v4/index.json`, with `mp3quran-4.ppp` alongside it. The original publisher is retained, and earlier packages/catalogs, including combined v3, remain preserved. Refresh/restart after updating to clear cached sample feeds. No publication, installation or host change is performed.

## Rights

See packaged [`MP3QURAN_NOTICE.txt`](src/main/resources/MP3QURAN_NOTICE.txt) and [`QURAN_TEXT_UNLICENSE.txt`](src/main/resources/QURAN_TEXT_UNLICENSE.txt). The provider adapts the existing AGPL Grayjay source revision; no JS runtime, Quran corpus, recordings or content thumbnails are bundled. The service icon is the official MP3Quran mark adapted to transparent monochrome for host tinting; unchanged source and regeneration instructions are under [`artwork/`](artwork/). Artwork belongs to its rights holders, not the provider's AGPL code license; redistribution/branding permission remains unreviewed. Quran text is fetched from the attributed quran-api repository, which carries The Unlicense. Verify any edition-specific upstream provenance/attribution, along with recording, timing and artwork/integration terms, before release. Do not equate public API access with permission to mirror copyrighted media or branding.
