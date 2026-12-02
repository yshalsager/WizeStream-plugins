# Small compiled-in helpers

`src/main/kotlin` is compiled into each provider's own JAR/DEX by the existing build convention. This is not a new installed plugin or runtime dependency.

- `ArabicKioskList` exposes Arabic picker/default labels while preserving each provider's original registered feed IDs and URLs. Both old IDs and new Arabic labels resolve. The public link-handler factory accepts either ID and returns the Arabic picker label; extractor IDs remain the old stable IDs. Existing source-specific overrides (QuranicAudio's `root` alias and Tilawat's captured URL mode) are retained.
- `Surahs` provides the factual 114 Arabic surah names for QuranicAudio's titles/filter choices and MP3Quran's cold-filter fallback. English search aliases and explicitly selected upstream catalog languages are not removed.

The shared test runs against every provider's actual manifest and factories. It verifies Arabic picker/filter labels, default selection, legacy-ID lookup, URL/factory round trips and no network work during picker construction. Host-owned channel-tab labels still follow the host language; protocol names such as `tracks` are not translated. A host-saved custom tab title may remain cached until the user renames or re-adds it; subscriptions and content identities are not rewritten.
