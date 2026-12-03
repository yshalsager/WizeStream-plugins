# عبد الكريم الخضير

Native API 2.0 audio plugin, source version 1 / 0.1.0, WizeStream 1.56.0+, Android API 24+.

- **Feed/Kiosk:** **التعليق على تفسير القرطبي** (unchanged default), **التعليق على الموافقات**, and **الموقظة في علم مصطلح الحديث** open real series in lesson order, with pagination where the site provides it. الموافقات uses the site's `index.php` alias for continuation because the bare URL repeats page one.
- **Browse and search:** Open **تصفح السلاسل** from Related or an empty provider search to browse playlists from the [official lessons directory](https://shkhudheir.com/lessons). Follow the directory and add it as a Channel tab to pin it. Search by Arabic series title or open a public series link directly. The plugin does not claim full lesson/fatwa search.
- **Playback:** Official scientific lesson and recorded fatwa links open their MP3s. Text-only entries report no audio. The fatwa listings do not identify which entries have recordings, so there is no fatwa feed. Dates and durations are not inferred.

`gradle :shkhudheir:test :shkhudheir:liveTest` checks series title search and cold continuation, and exercises the live directory, page two of the featured series, and 128-byte reads from a lesson and a recorded fatwa. The server may return HTTP 200 instead of 206 for tiny range requests; the test closes the response after reading the sample.

Earlier signed test build: `build/testing/shkhudheir-v2/index.json`, with `shkhudheir-2.ppp` alongside it. The original feed ID/URL and version 1 package are unchanged. The package includes the [official site icon](artwork/README.md), adapted for host tinting. Android playback, seeking and icon display are not yet verified. Review recording and branding permissions before public redistribution.
