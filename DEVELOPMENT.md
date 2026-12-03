# Development

This repository builds native Kotlin WizeStream plugins as independently versioned `.ppp` packages and signs them into one combined catalog. It does not require an app source checkout for ordinary builds.

## Requirements

- Java 21 and Gradle 9.5.1, pinned in `mise.toml` / `mise.lock`.
- A compatible `wizestream-plugin-api.jar` and Android SDK platform `android-37.0` for packaging.
- `mise`; run `mise trust` and `mise install java gradle` once.

Provide the SDK using `PLUGIN_SDK_JAR`, `-PpluginSdkJar=/path/to/wizestream-plugin-api.jar`, or the ignored default `.sdk/wizestream-plugin-api.jar`. Set `ANDROID_HOME` or use root `local.properties` with `sdk.dir`. `mise run sdk` can export the pinned SDK from the exact upstream checkout recorded in `SDK_COMMIT`; ordinary builds do not check out or build WizeStream.

## Common tasks

```sh
mise run check                    # build logic and offline provider tests
mise run test -- quranicaudio     # one provider's offline tests
mise run test-live -- quranicaudio # opt-in live tests; contacts upstream services
mise run build -- quranicaudio    # one unsigned .ppp
mise run build-all                # unsigned packages for included providers
mise run test-build               # native packaging/signing/catalog integration tests
mise run verify-repo              # verify repository artifacts and publisher pin
```

Live tests contact third-party services. They are opt-in and may fail because an upstream site is unavailable; routine checks are offline. See each `plugins/<name>/README.md` for provider-specific checks and limitations.

## Signing and releases

Do not create a new publisher identity for an existing installation. Production signing is handled by the protected GitHub release workflow; local development builds do not publish. Release procedure, device-coverage evidence and update safeguards are documented in [`RELEASE_CHECKLIST.md`](RELEASE_CHECKLIST.md).

## Adding or changing a provider

Each provider owns its manifest, stable `pluginId`, version code, source, tests and package. Preserve the ID and publisher key for updates, and raise `versionCode` for every published package change. Keep host-provided libraries out of the package and add notices for any new dependencies or derived code. Run offline tests and packaging checks before proposing changes. Shared source is compiled into each plugin package; there is no separately installed shared plugin.
