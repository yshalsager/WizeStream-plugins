# Native Tilawat Al Haramain validation — unpublished

## Scope and resolved transport findings

The module is registered as `:tilawatalharamain`, version `8 / 0.1.7`, with only implemented native extractors. The initial prototype stopped on the host redirect contract. Following explicit authorization for a provider-private standard HTTPS transport and disposable test keys/certificates, it now uses `TilawatHttpsTransport` for site pages/forms, not the host downloader. No host/SDK changes or new dependencies were made.

Verified against the clean read-only host checkout at `f219fa1880997de913b534dd59ba39a07d4c56e2`:

- `DownloaderImpl.java:83–84,208–213` uses a redirect-enabled shared client and ignores `Request.followRedirects()`. Private connections now disable redirects themselves and reject all 3xx before reading the body.
- `extractor/NewPipe.java:177–193` installs permissive global URLConnection certificate/hostname defaults. Every private connection instead receives its own explicitly initialized SSLContext and verifier.
- The supplied Android-24 Conscrypt snapshot at `/tmp/wizestream-android24-trustmanager.java:361–375` invokes the global verifier for HTTPS endpoint identification. A verifier callback alone is also not an unconditional JVM gate. The private delegating X509 trust manager therefore performs real platform chain validation **and mandatory exact-apex leaf DNS SAN identity during authentication**, independent of either default/callback behavior.
- `App.kt:225` installs the default `AppProxySelector`; its installation also provides the scoped Java Authenticator. The transport uses ordinary `URL.openConnection()`, with no explicit proxy, fallback-direct path, private host reflection or global network-state changes.

Production accepts only canonical HTTPS requests to `tilawatalharamain.com:443` and supported site paths, with no userinfo/query/fragment. Exact legacy HTTP shares are normalized locally, never fetched over HTTP. Certificate identity accepts only an ASCII type-2 DNS SAN exactly equal, case-insensitively, to the fixed apex. Real chain validation remains mandatory. Wildcard/CN/IDNA matching is not implemented. The original platform/app trust manager is preserved on every API level, including hostname-specific policy. No roots or certificate stores are added/rebuilt. The old legacy augmentation and certificate resources were removed; an older API-24 trust configuration lacking the site's chain now fails closed rather than losing its policy. Historical version receipts below describe the former behavior, not current guarantees.

Streaming bodies are capped at 4,000,000 bytes; connect/read timeouts, an elapsed read-loop deadline, header/form limits, closed streams and unconditional disconnect apply. URLConnection cannot override CookieHandler per connection, so a process-global CookieHandler causes a clear fail-closed error rather than borrowed cookies. No global handler is installed by the pinned app. Media and native YouTube stay on the host path, without provider session headers.

Required `lase` cookie liveness/applicability is checked before every uncached data request; missing/deleted/expired cookies cause that mosque's bootstrap/selection to be renewed before the GET, avoiding silent default-Makkah data. XSRF alone is insufficient. 419 renewal remains bounded to one retry. Opaque/missing-host URLs reject safely; local Arabic suggestions/collection matching normalize variants without altering server search form text.

## Version 8: whole-provider review fixes

All five findings from the whole-v7 review are addressed. (1) `platformTrust()` now retains the original platform manager without copying accepted issuers or adding roots; the legacy reflection/hash/merge helpers and public certificate/notice are deleted. This preserves rejection policies, not just trusted certificate lists. Old Android 7 images lacking the required trust chain fail closed; no Android compatibility claim overrides certificate policy. The complete production TLS path is tested with an otherwise trusted exact-SAN certificate explicitly rejected by its supplied platform policy: handshake fails before any origin HTTP bytes. Modern hostname-aware Android rejection and mandatory SAN checks remain covered.

(2) Reused sessions reconfirm the selected mosque via the existing public POST before uncached GETs. Lost server-side mosque state can no longer silently return default-Makkah data under a Madinah cache key in the regression. A selection 419 uses the bounded renewal path, and any failed selection discards the session so a later search cannot reuse an unconfirmed city. The fixture returns a default-Makkah HTTP 200 for unselected GETs; this failure is not hidden behind a test exception. (3) Playlist uploader URLs now use the same parent breadcrumb as their labels, verified through real SDK PlaylistInfo. (4) Category cache keys omit representation type, so feed/channel/playlist share one GET while country/query boundaries remain intact. (5) The unused computed `Ref.section` getter is removed.

`/tmp/wizestream-tilawat-v8-check.log` records **47 offline tests** (40 provider + 7 transport), the full production live check of all 65 feeds and existing navigation/media cases, root check and D8 packaging passing. An initial offline failure exposed the fixture only supplying Retry-After on data GETs; the new selection POST now sees it, so the fixture consistently supplies the same two-second header on all 429 responses. The existing cooldown assertion is retained. The owned module build was cleaned so removed trust-anchor resources cannot linger in the package; ZIP inspection confirms both are absent. Package SHA-256: `b28a567107a227ffd0cf408060377c2c251280d6a7df98cd39ea411d9ced7a69`.

V8 is not device-retested; no phone/data changes or public release. Prior signed test bundles are preserved, and other-provider bytes/SDK/host code remain untouched. Existing documented host-sharing/card-menu limitations are unchanged.

## Version 7: actual main feed-picker entries (historical)

The owner clarified that main entries should work like Shawared's recording feeds, not require the Follow/Channel browse-page workaround. Version 7 registers **65** native recording-only kiosks: the unchanged four Recent/Random feeds plus **61** verified Quran leaf collections, 34 Makkah and 27 Madinah. The public hierarchy was traversed once through the production private transport, with directory pagination, a 100-page-per-city bound and 250ms pacing. It visited 75 category pages; all 61 included leaves had actual direct recordings, and no mixed parent had direct recordings to omit. `/tmp/wizestream-tilawat-feed-inventory.json` holds public labels/paths/counts only; `/tmp/wizestream-tilawat-feed-inventory.log` records traversal, never session values. Production `TilawatFeeds.kt` stores only labels/real IDs, not counts or private data. Repeated reciters retain their distinct genuine collection/variant titles rather than being merged incorrectly.

Picker construction is offline, using the same preset-registration pattern as Shawared. Selecting a collection feed fetches that one actual category and paginates its current stream rows; no per-card detail fanout, remote discovery crawl, invented IDs, directory cards or fabricated 114-track catalog. Strict `collection-feed` references accept only Quran category paths, and kiosk routing rejects paths/cities not in the snapshot. All previous feed URLs/IDs/default, browse pages, saved search section IDs, mode ownership, media and TLS behavior are retained. The snapshot is an explicit known limit: reviewed updates are needed when the website changes its collection inventory, preserving existing saved feed IDs.

`/tmp/wizestream-tilawat-v7-check.log` records **44 offline tests** (37 provider + 7 transport), the expanded production live check, root check and D8 packages passing. Regressions cover all 65 picker entries with zero requests, unique labels and 34/27 counts, real SDK KioskInfo for Badr's stream feed, no metadata errors/fanout, captured modes and restored/foreign continuation behavior. The four original feed checks remain intact. The live test opens **all 65** feeds: each original still has five cards, every collection has real stream rows with the correct city/owner, followed by the existing browse/reciter/Top4Top/media checks. This is not Android home-picker or playback proof. Package SHA-256: `26508025d9a1f0ab09bbdf7ebb051a487338f6e35b7f47f485de74c3a7d5c5c3`.

No new dependencies, host/SDK/settings modifications, device operations, data reset or public release. The other provider's in-progress main-worktree changes remain untouched. Existing external category-share and card-menu identity limits still apply; the new home feeds are explicit provider-owned recording kiosks.

## Version 6: native YouTube channel ownership at the explicit entry point (historical)

The owner reported a valid `https://www.youtube.com/channel/UCKhfVQD2rleusA3sn2S1zSw` being requested under Tilawat and rejected by its channel factory. Pinned-host inspection finds a matching path: `StreamDialogDefaultEntry.SHOW_CHANNEL_DETAILS` asks `SparseItemUtil.fetchUploaderUrlIfSparse` for a missing uploader URL, then opens it using the original StreamInfoItem service ID. The sparse helper returns only the native resolved URL, losing its YouTube owner context.

A small `getChannelExtractor(String)` override checks only the native YouTube channel factory and delegates accepted channel URLs to the whole native YouTube extractor. Non-YouTube strings use the original superclass/strict Tilawat handlers. Tilawat's own URL factories remain unchanged and continue rejecting YouTube URLs; no global routing claims, raw-stream DTO copying, custom YouTube client, host or SDK change is made. SDK ChannelInfo takes the extractor's YouTube ID, and the pinned ChannelFragment updates its service ID from that result before tabs/subscription controls, avoiding a chain of plugin-owned YouTube wrappers.

`/tmp/wizestream-tilawat-v6-check.log` records **41 offline tests** (34 provider + 7 transport), the existing production live-site check, root check and D8 packaging passing. New tests invoke the exact String entry point through StreamingService for the reported channel and a handle, check the actual native extractor class/service/serialized handler, require zero downloader calls, keep Tilawat's public channel matcher strict, preserve ordinary city navigation and reject foreign lookalikes/file/video URLs. No real YouTube channel extraction, Android context-menu flow or player execution was tested. Package SHA-256: `6ba1126383d516f65d6ffb226cefa5a1260215fa07af5eaf3dc2af3cefc35305`.

The external category-share/PeerTube collision and recording-card subscription-state limitations remain documented, not claimed fixed. Use Follow/Unfollow on the opened canonical/native page. Previous test bundles and other-provider bytes are unchanged; no phone/data changes or public release occurred.

## Version 5: Top4Top MP3 compatibility and share-routing boundary (historical)

The owner reported `No supported public MP3 or YouTube source` for `/prayers/19164`. The page contains a valid `https://h.top4top.io/m_29160vxhm8.mp3` audio source, rejected by the former media allowlist. Version 5 permits only single-letter Top4Top upload shards `a`–`l` under the exact `top4top.io` domain, with the existing HTTPS/authority/port/MP3-path/audio-MIME checks. Site-form transport and its cookie/header boundaries are unchanged; media descriptors have no provider request headers. No TLS or host-policy relaxation is introduced.

`/tmp/wizestream-tilawat-v5-check.log` records **39 offline tests** (32 provider + 7 transport), the production live check, root check and D8 packaging passing. The new regression checks legitimate shard hosts, lookalikes, arbitrary subdomains, HTTP, userinfo, ports, non-MP3/MIME rejection, and the actual old prayer through SDK StreamInfo in both audio/video preference modes. Live production extraction finds that Top4Top source and a separate cookie-less HTTP client confirms a 32-byte **206 / audio/mpeg** response. This is not Android player proof. Package SHA-256: `9265c4fab391b1a7bf8c4744652ad4b88e3830e5b0553d316d21de9949f2a47c`.

The owner's separate shared-category report selects PeerTube, not Tilawat. Read-only host inspection shows `NewPipe.getServiceByUrl` chooses the first matching service, built-ins precede plugins, and PeerTube's channel matcher accepts any `/c/` substring without an origin check. An isolated actual-SDK global-router probe with the registered v4 provider confirms `/quran/c/52?...` chooses PeerTube while `/quran/4517?mosque=makkah&mode=audio` and `/?mosque=makkah` choose Tilawat. URI handlers are unchanged in v5. No host code/service order is modified, and normal external category sharing is not claimed fixed. Use in-app provider-owned navigation or share a recording/root URL; do not disguise or broaden untrusted URL acceptance to evade the host classifier.

Version 5 is not device-retested; no phone/data changes or public release occurred. Other-provider packages remain unchanged. Work was isolated in `build/worktrees/tilawat-top4top` to avoid unrelated ongoing main-worktree changes.

## Version 4: recording-card reciter navigation (historical)

The owner reported that clicking **بدر التركي** opened **تصفح مكة**. Recording-card `uploaderName` contained the real reciter but `uploaderUrl` unconditionally referenced the generic city root. Quran cards now emit a strict recording-backed `reciter` channel reference; on opening, a shared channel/tab resolver reads the recording's actual Quran-category breadcrumb and returns the canonical collection handler. This avoids guessed reciter IDs, per-row metadata fanout, and duplicate per-surah subscriptions. Other named authors without a supported real destination are no longer linked to the root. Missing/foreign-section collection metadata fails clearly rather than falling back to the city page.

Ordinary public HTTPS probes confirmed `/quran/4517` links to **المصحف المرتل للشيخ بدر التركي** at `/quran/c/52`. The expanded production-transport live test opens Badr's listing author link and verifies that exact canonical page, name, populated recordings and clean SDK metadata. `/tmp/wizestream-tilawat-v4-check.log` records **38 offline tests** (31 provider + 7 transport), the live check, root check and D8 packages passing. Regressions cover search-card serialization, no listing detail fanout, canonical convergence across surahs, preference/city preservation, direct tab restoration, unsupported author links and missing-parent failure. Existing recording URLs/feed IDs/TLS/source-routing policies remain unchanged.

Independent review found a stock-host limitation: recording-card subscription menu state looks up the raw alias URL locally (`InfoItemDialog` / `StreamSubscriptionActions.isSubscribed`), while following stores the canonical collection URL. It can therefore offer Subscribe even when the real collection is followed. The documented workaround is to use Follow/Unfollow on the opened canonical collection page; no host edits or per-row metadata fanout are introduced. This is a known compatibility limit, not a claim that card-menu subscription state is verified correct.

Version-4 package SHA-256: `1afac57fd45f34c34d7964f8a27a0d7deedbe10c49cc632c6fb2776cd8d4b66e`. Version 4 has not been device-retested; previously saved queue/playlist uploader URLs are not rewritten. Prior test bundles remain preserved, no phone was accessed or data reset, and no public release was made.

## Version 3: clear city/section navigation (historical)

The owner reported version 2 working, then approved two primary city browse pages with all four sections. Version 3 (`3 / 0.1.2`) exposes **تصفح مكة** and **تصفح المدينة**, followed by all eight explicitly city-labeled section shortcuts in MP3 Related. Each city's native Channels tab lists **المصاحف والقراء**, **الفروض**, **التراويح**, **المنوعات**, in that order. City and section pages can be followed/pinned as Channel home tabs; automatic directory kiosks or automatic home configuration are not claimed. Existing four recording feeds, URLs, source hierarchy, captured modes and TLS policy are unchanged. Browse order is separate from the stable 101–104 search section IDs; old section-name query aliases remain supported.

`/tmp/wizestream-tilawat-v3-check.log` records **36 offline tests** (29 provider + 7 transport), the production-transport live test, root check and D8 packaging passing. New tests cover all ten typed/serializable local entries with zero metadata requests, both city roots through the real SDK `ChannelInfo` pipeline with no metadata errors, all four sections and reciters first, stable saved search section IDs and old/new labels. The expanded live check opens both roots and all eight section pages before the previous feed/search/hierarchy/media checks. An initial normalization regression from renaming the singular Quran label was fixed by preserving the old search alias, not weakening the test.

Version-3 package SHA-256: `c63a4112abcfbfd8d69176afb9b090548a1b0f225de13a57a8823831befd2833`. No Android device was accessed or data reset; v3 is not device-retested. Artwork permission remains unreviewed and no public release is authorized. Earlier test bundles are preserved.

## Version 2: Android domain-specific trust correction (historical)

The owner reported version 1 failing before loading a Makkah kiosk on Samsung A52s / Android 14 (API 34), WizeStream `1.56.0-musicless.1`. The platform `RootTrustManager` rejected the wrapper's two-argument `checkServerTrusted`: domain-specific configurations require a hostname-aware check. Prior JVM/live-site tests did not exercise that Android policy.

Version 2 uses the public Android `X509TrustManagerExtensions` API with the fixed site hostname, preserving real platform chain/domain policy before the existing mandatory leaf SAN check. Reflection targets only that public platform API, never private host classes. Two-argument validation remains only on non-Android JVMs. Android rejection is unwrapped and propagated, never retried through a weaker path; missing/unsupported reflection contracts fail closed. Redirect, proxy, cookie, body-limit and root policies are unchanged.

`/tmp/wizestream-tilawat-v2-check.log` records `:tilawatalharamain:test :tilawatalharamain:liveTest check pluginPackages`: **33 offline tests** (26 provider + 7 transport), one production-transport live test, root check and D8 packages passed. Two new contract regressions simulate the Android public API using a trust manager that rejects the old two-argument path: fixed-host validation succeeds, domain-policy rejection is propagated with no fallback, unsupported API contracts fail closed, and CN-only certificates still fail the mandatory SAN check. This is JVM simulation of the Android API contract, not execution on Android.

Version-2 package SHA-256: `2e610c122b098e4ee53232a5216fb830b1b93ac5e16e90415caa14d348deb467`. Version 1 and its signed test bundle remain preserved. Version 2 is an in-place test update (`2 / 0.1.1`) with the existing publisher; it is not publicly released and has not been device-retested. QuranicAudio and FAQieh package bytes remain unchanged.

## Version 1 commands and results (historical)

All real Gradle invocations ran serially as one heavy job at a time with:

```text
JAVA_TOOL_OPTIONS=-XX:ActiveProcessorCount=2
ANDROID_HOME=/home/yshalsager/Android/Sdk
nice -n 10 gradle --max-workers=2 ...
```

Logs below are ignored local files under `build/validation/` in `/home/yshalsager/repos/WizeStream-plugins/build/worktrees/tilawatalharamain`:

| Command suffix / command | Result | Log |
| --- | --- | --- |
| `:tilawatalharamain:test` | **31** offline tests passed: 26 provider + 5 transport/TLS tests | `tilawat-test.log` |
| `:tilawatalharamain:liveTest check` | One production-transport live test passed; root check passed (31 Tilawat, 35 FAQieh, 21 QuranicAudio offline tests, up-to-date where applicable) | `final-live-check.log` |
| `-p buildSrc test` | All **9** build-logic unit tests passed, including disposable signing guards | `buildsrc-test.log` |
| `-p buildSrc test repositoryBuildTest` | Full native integration passed for three providers plus a fourth packaging fixture; unit tests up-to-date | `native-integration.log` |
| `pluginPackages` | All three unsigned packages validated; new Tilawat D8 output built, unchanged providers up-to-date | `plugin-packages.log` |
| `/usr/bin/python3 scripts/test-export-sdk.py` | **7** offline guards passed, temporary fake SDK/Gradle fixtures only | `exporter-guards.log` |
| `/usr/bin/python3 scripts/test-publish-release.py` | **8** offline guards passed, stubbed GitHub CLI only | `publisher-guards.log` |

No existing test expectations were weakened. Re-registration fixes the earlier integration mismatch: its expected packages enumerate every manifest directory, while packaging uses included projects. The unchanged native integration now exercises all three real providers plus its fixture, D8, temporary key reuse, combined catalog signatures, stale-package removal and disposable upgrade cases. Only its temporary workspace is signed; no real repository catalog or production key is used.

## What the tests establish

**Actually live:** the opt-in test uses the exact production private transport after `NewPipe.init()` poisons TLS defaults, with a host downloader that fails if used for site requests. It completes public hidden-token/Set-Cookie/bootstrap and mosque-selection/search forms for independent Makkah/Madinah sessions, checks all four five-card home feeds and distinct Quran catalogs, parent `/quran/c/67` leading to leaf `/quran/c/61`, parent `/quran/c/68`, the current leaf's actual 114 recordings, native MP3 metadata for `/quran/1`, and MP3-only `/prayers/37322` under video preference. A separate cookie-less media client receives 32 bytes via HTTP 206 `audio/mpeg` from the official audio source. No full audio download or YouTube stream request is made.

**Owned loopback TLS/proxy:** actual production URLConnection traffic routes through an installed default ProxySelector to one bounded loopback CONNECT+TLS endpoint at a time. The endpoint terminates TLS itself and never forwards or resolves the requested external origin. Disposable keytool certificates/stores cover trusted exact-apex SAN success, untrusted-chain rejection, trusted wrong SAN with a matching apex CN rejection, and trusted CN-only/missing-SAN rejection. Every negative case asserts a certificate-related SSLHandshakeException and **zero tunneled origin HTTP bytes**, not merely missing cookies. Each case uses isolated TLS contexts. CONNECT contains no site Cookie/CSRF headers. Actual redirects cause no second origin request. Endpoints/streams are closed, threads bounded/joined, and JVM proxy/authenticator/cookie/NewPipe/TLS globals restored in finally.

**Other fixtures:** malformed/non-ASCII/wildcard/trailing-dot/NUL/missing identity entries, legacy-only root merging, streaming/declared-size bounds, all 3xx statuses, origin validation, global-cookie refusal, both HTML list structures, nested/direct/empty collections, no detail fanout, required-cookie renewal before a would-be default-Makkah 200 GET, public form failures/419/429, profile isolation, Arabic matching/server text preservation, kiosk IDs, preference capture, native page/item serialization, snapshot fingerprints, native YouTube ownership and Related timestamps without YouTube networking. HTML fixtures are deterministic minimal reconstructions, not verbatim token-bearing probe pages. Anonymous tokens/cookies remain in service memory only, never persisted, printed, or placed in media DTOs.

## Package integrity

`build/validation/packages.sha256` records:

```text
1a19a12af13be074a7af2d2d506cbadcb378b300b4ff0da9af87400455120dfe  plugins/quranicaudio/build/plugin/quranicaudio-1.ppp
7837130eb179df67c47310c0b754e5c431b494b961ae2759bef94e7fb2982052  plugins/faqieh/build/plugin/faqieh-1.ppp
2620f0027b48b4d883977830bbf985fbc0f72db6df638a68887390d6024b99cb  plugins/tilawatalharamain/build/plugin/tilawatalharamain-1.ppp
```

QuranicAudio exactly matches the owner's required published SHA-256; FAQieh retains the same digest as the initial baseline build. Their source/version/package inputs and root NOTICE/LICENSE were not changed. The SDK symlink/target remain unchanged at SHA-256 `f1ea273b8c4e7abc322eaf683d8f54129a7b9427ca4ced42566d43a6511d874b`. No SDK export was performed (export guards use only temporary fakes). Original wordmark/probe source both hash to `fe340b4a53d7c8eda00649dec830df3e0c789d5a1eb93efd7cd0de06ef67cedf`.

## Remaining limits

No Android device/emulator, API-24 Conscrypt execution, minified host, actual MP3 player, real YouTube playback/captions, host pinning/history/restoration or profile switching was exercised. JVM handshake/root-policy coverage is not Android execution proof. Collections search deliberately covers the immediate section index, not recursive descendants; HTML/server behavior can change; snapshots expire; auto-enqueue must remain off for manual Play video; artwork redistribution permission is unreviewed. Exact-apex SAN policy intentionally rejects otherwise-valid wildcard-only/CN-only replacements.

No push/merge/tag/release/upload, production-key access, real-catalog signing, host/SDK change, or device operation occurred. Only explicitly authorized disposable test certificates/keys and temporary integration catalogs were generated/read/signed.
