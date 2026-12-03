# صالح آل الشيخ

Native audio provider, v1 / 0.1.0, WizeStream 1.56.0+, Android API 24+.

- **Feed/Kiosk:** المحاضرات (default), الخطب, and الفتاوى الصوتية. Lectures and recorded fatwas follow the site's next-page links. The sampled sermons fit on one page. Only entries with an official MP3 are exposed.
- **Search:** Arabic title matching across the paginated sections, with optional section filtering. The tested Drupal search URL returned 404, so search reads the same public audio listings and caches the parsed pages for an hour. The initial live catalog had five lecture pages, one sermon page, and five fatwa pages. Search stops with an explicit error if a section grows beyond its eight-page safety bound; feed pagination is independent.
- **Playback:** MP3 URLs retain their original escaping and serve as recording IDs. If a link is opened without cached metadata, the decoded filename is used as the title. No fabricated durations, dates, playlists, or text-only audio entries.

## Validation and packaging

Run `gradle :salehaf:test :salehaf:liveTest`. The live test covers all three feeds, lecture and fatwa continuations, search finding a recording beyond the first page, and a 128-byte MP3 range read. The signed local catalog is `build/testing/salehaf-v1/index.json`, with `salehaf-1.ppp` alongside it.

The first package includes the [official site logo](artwork/README.md) adapted for host tinting. Android behavior is not yet verified. Review recording and branding permissions before public redistribution.
