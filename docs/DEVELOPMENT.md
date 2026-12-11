# Development

```bash
cd phone && ./gradlew :app:assembleDebug :app:testDebugUnitTest   # JDK 17
```

The app bundles the dashboard from `web/` at build time. When the ride file
parser or the ride stats change, bump `PARSER_VERSION` in `RideParser.kt`:
the app then rebuilds every ride from the files it keeps.

## Releases

Push a tag `app-vX.Y.Z` that matches `phone/VERSION`. `release.yml` checks the
tag, builds the signed APK and publishes a GitHub release, which the app's
updater reads. The signing key is in `phone/keystores/` (git-ignored) and in
the `AVINOX_KEYSTORE_B64`, `AVINOX_STORE_PASSWORD`, `AVINOX_KEY_ALIAS` and
`AVINOX_KEY_PASSWORD` Actions secrets. A fork needs its own key, its own
`applicationId`, and its own repository in `Updater.REPO` (`Updater.kt`), or
its updater offers this repository's releases.

