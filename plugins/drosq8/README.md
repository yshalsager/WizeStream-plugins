# DrosQ8 — دروس الكويت

Native API 2.0 audio plugin, source version 1 / 0.1.0, WizeStream 1.56.0+, Android API 24+.

- **Feed/Kiosk:** **دروس الشيخ محمد هشام طاهري**, a paginated official category. Its Arabic title reflects the actual category; the Grayjay default uses that same category, not a sitewide latest archive.
- **تصفح الأقسام:** Open from an empty search or Related; follow the directory and add it as a Channel tab to pin it. Nested folders stay separate. A category with direct audio exposes Tracks and its own playlist, in site order.
- **Search:** The public site's POST form returns recordings and matching folders. The sampled result had no server continuation. A GET with the same search term returned the homepage instead.
- **Playback:** Official lesson URLs and same-site `/upload/` MP3 links. No live, video, text-only entries, or fabricated durations. The plugin uses the host downloader and Jsoup; no extra runtime dependency.

## Research and validation

The audio directory is `/cat/218`; `/cat/221` and `/cat/221/2/` return distinct recording pages. `/cat/313` is a direct three-lesson series in the tested sample. The search form at `/cat/search` returned lessons and folders for `التوحيد`. The Java live test exercises those routes, resolves `/play/25058`, and reads a 128-byte MP3 range (`206`). Offline tests cover cold continuations, foreign cursor rejection, sidebar exclusion, folder and playlist routing, form encoding and direct MP3 resolution.

Run `gradle :drosq8:test :drosq8:liveTest`. Earlier signed test build: `build/testing/drosq8-v2/index.json`, with `drosq8-2.ppp` alongside it. Version 2 adds the [official site wordmark](artwork/README.md) for host tinting. Restart WizeStream after updating. Version 1 remains unchanged. Android playback, seeking, pinning and icon display are not yet tested; review audio and branding terms before public release.
