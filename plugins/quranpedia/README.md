# Quranpedia — الموسوعة القرآنية

Native API 2.0 provider, source version 1 / 0.1.0, WizeStream 1.56.0+, Android API 24+.

- Feed/Kiosk: **المكتبة الصوتية** (unchanged default), **التلاوات المجوّدة**, and **الروايات الأخرى** (known non-Hafs narrations). All three paginate whole-surah recordings.
- Search **التلاوات** for recordings, **المصاحف** for complete or partial collection playlists, or **القراء** for reciters. Open **تصفح القراء** from Related or an empty reciter search, then open a reciter to see their playlists. To pin the directory, follow it and add it as a Channel tab in WizeStream.
- Related shows the same surah by other reciters and nearby available surahs from the current collection. Reader pages follow the API’s reciter groups and anchor links to catalog collection IDs, not name strings or array positions. A removed group anchor may require reopening the directory. Existing recording, playlist and library links are unchanged.

Catalog: [Quranpedia’s live `/v1/reciters` API](https://api.quranpedia.net/v1/reciters), fetched with the host downloader and cached in memory for one hour. No bundled dump, recordings, or new dependency. Only entries from the verified surah CDN are exposed. The sampled catalog had 295 such collections; 77 ayah collections are out of scope, and two other surah collections point to `cdn.quranpedia.net`, which did not resolve during validation. No durations or timing metadata are inferred. Review recording/integration terms before public release.

Earlier signed test build: `build/testing/quranpedia-v3/index.json`, with `quranpedia-3.ppp` alongside it. The [official Quranpedia mark](artwork/README.md) is unchanged since v2. Earlier packages remain unchanged.

Offline tests cover partial playlists, cold feed continuations, Arabic search, public links and bounded reads. Representative complete and partial surah files returned `206 audio/mpeg` for a 128-byte range. These checks do not establish device playback or availability of every recording.
