# WizeStream plugins

Standalone native-plugin build tooling, with independently versioned packages and a combined signed installation catalog. Provider modules are added separately; this initial tooling snapshot includes none yet.

## Toolchain and SDK

Run `mise install java gradle` for pinned OpenJDK 21.0.2 and Gradle 9.5.1. Normal plugin builds consume `PLUGIN_SDK_JAR`, `-PpluginSdkJar`, or `.sdk/wizestream-plugin-api.jar` and do not require app source.

The optional `mise run sdk` exports from a clean upstream WizeStream 1.56.0 checkout matching `SDK_COMMIT`, verifies `SDK.sha256`, and atomically installs the JAR. Set `WIZESTREAM_DIR` to that checkout or use `build/sdk-source`. SDK export requires the host's Android prerequisites; ordinary package builds use Android platform `android-37.0` and build-only D8 9.2.41.

## Checks and packaging

- `mise run check`: build-logic tests and checks for all registered providers.
- `python3 scripts/test-export-sdk.py`: offline SDK export-guard tests.
- `mise run build-all`: unsigned packages for registered providers.
- `mise run generate-key`: explicit one-time persistent publisher-key creation; never overwrite or replace an established pair.
- `mise run repo`: aggregate, sign, and verify a catalog against `publisher-key.pub`.
- `mise run verify-repo`: verify existing artifact bytes without rebuilding.

Packages must retain their permanent ID/publisher and increment their own version code when published bytes change. Never commit signing keys, exported SDK binaries, or generated packages. Release promotion requires exact-artifact device acceptance; build checks alone do not prove Android runtime compatibility.

## License

Provider source is AGPL-3.0-only (`LICENSE`); build tooling is GPL-3.0-or-later (`LICENSES/`). See `NOTICE.md` for attribution and artwork exceptions.
