# QuranicAudio — native recording library

Version **3 / 0.1.2**, native API 2.0, WizeStream **1.56.0+**, Android **API 24+**. No host changes, browser bridge or new runtime dependency.

## Recording feeds and search

All five feeds now paginate actual available surahs across their reciters, not just surah 1. The default is **المكتبة الصوتية**; the four section feeds retain their existing labels and URLs. Root Tracks and audio search share the same bounded browser. A reciter-name search lists that reciter's actual tracks; surah/section/reciter filters still restrict results. Reciter and playlist searches remain typed directories/collections, not fake recording cards.

Each page contains up to 24 actual recordings. It reads at most five reciter manifests per raw extractor page, only for that page; it never loads every reciter's metadata eagerly. Known-empty manifests can be skipped, unavailable metadata raises an error rather than inventing tracks, and an exhausted sparse-scan budget asks for a narrower query. Host keyword/channel blocking follows the SDK's own search behavior: it may request four raw pages in one public search call, hence at most twenty manifests when all those pages are blocked. A public-method regression covers that bound; the SDK intentionally ends fully blocked retry chains. Unknown durations stay unknown. Direct playback and Related remain cached-only and never wait for a manifest lookup.

The manifest parser verifies reciter ID/path, per-file reciter/surah IDs, MP3 extension and the actual filename. Partial collections and collections without surah 1 remain partial. The 16-reciter service-local cache is retained. Catalog and file metadata use closed streaming reads capped at two MiB and a requested 30-second timeout; network I/O is outside cache locks. The catalog remains profile-bound and persisted for 24 hours; failed refreshes do not overwrite valid saved data.

## Saved links and continuations

- **Featured / root / مختارات / المكتبة الصوتية** all resolve to the original default feed URL.
- Existing four section-feed IDs/URLs, track IDs, reciter channels and real playlists are unchanged.
- New full-library cursors identify the reciter and next surah. A cold service can resume without a warm file cache; a removed reciter reports a changed catalog.
- Old sampler candidate-offset cursors remain accepted. Audio-search offsets account for the original selected-surah list, including multi-surah queries and unavailable candidate slots.
- Existing direct-reciter and playlist offset continuations keep their original interpretation. Upstream changes before a cursor are not retroactively inserted; refresh to see them.

## Validation and packaging

```sh
nice -n 10 mise exec -- gradle --max-workers=2 :quranicaudio:test
nice -n 10 mise exec -- gradle --max-workers=2 :quranicaudio:liveTest
ANDROID_HOME=/path/to/sdk nice -n 10 mise exec -- gradle --max-workers=2 :quranicaudio:repositoryEntry
```

Feed regressions cover partial/empty manifests, cross-reciter cold continuations, legacy IDs/factories/offsets, bounded sparse scans, stream closure/body limits, and independent concurrent manifest requests. The live check exercises first/next pages, all five feeds, real partial collections, search/playlists and a tiny official MP3 read. It does not prove Android playback.

Validation passed: **30 offline provider/shared tests**, the expanded official-site live check, root check (**279 tests across ten providers**), native DEX/signing/catalog integration and final signed-catalog verification. Read-only review is clean. All 61 earlier package files remain byte-identical across the two Quran-provider updates.

Signed update: `build/testing/quranicaudio-v3/index.json`, with `quranicaudio-3.ppp` alongside it. The original publisher is retained; released v1, supplied v2 and all earlier catalogs/packages remain preserved. Refresh/restart after updating to replace cached samples.

Official artwork and provenance remain under `artwork/`; no recordings or player scripts are bundled. Content/artwork/integration rights remain public-release gates. No publication or device operation is performed. See the [repository README](../../README.md) for original release history and broader limitations.
