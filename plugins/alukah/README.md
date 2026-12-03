# Alukah — الألوكة (experimental)

Alukah v1 is opt-in (`-PincludeAlukah=true`) and excluded from normal builds and the default release catalog. The signed local candidate is `build/testing/alukah-v1/index.json`. It includes the official [site favicon](https://www.alukah.net/favicon.ico), converted to PNG; no HTML snapshots or audio are bundled.

- **Feed/Kiosk:** **برامج من أحكام القرآن** opens the featured book's parts. Book URLs open as playlists; track links use the site's file IDs and preserve the original part order.
- **Browse:** Open **فقه، منوع، المناهج الدراسية، المكتبة العامة** from an empty search or Related. Each category exposes paginated books as playlists. Search filters category names only; book-title search, library audio, and radio are out of scope.

## Evidence and next step

Ordinary desktop requests for the catalog, second page, featured book, and search returned HTTP 403 with a Cloudflare challenge. The first MP3 from the featured book returned `206 audio/mpeg` for a 128-byte read from the official media host. Offline checks against existing site snapshots verified all 16 parts in order and distinct pages in the **فقه** category. The app always requests metadata from the site and does not bypass the challenge.

Run `gradle -PincludeAlukah=true :alukah:test`. To include the local snapshot tests, set `ALUKAH_SNAPSHOTS` to the root containing `html/audio_books/15670.html` and `listing/audio_books/5002/{1,2}.html`. Before enabling the provider by default, verify that WizeStream can open a category, load the next page, and play two parts of a book on Android without special transport. Review media and branding terms before distribution.
