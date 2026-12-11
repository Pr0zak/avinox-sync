# Development

```bash
cd phone && ./gradlew :app:assembleGithubDebug :app:testGithubDebugUnitTest   # JDK 17
```

There are two builds. `github` is the APK on GitHub releases and updates
itself from them; `play` is the Google Play bundle (`:app:bundlePlayRelease`),
which has no updater and no permission to install packages, as Play requires.
Both use the application ID `io.github.pr0zak.zevosync` and the same signing
key, so either installs over the other.

The app bundles the dashboard from `web/` at build time. When the ride file
parser or the ride stats change, bump `PARSER_VERSION` in `RideParser.kt`:
the app then rebuilds every ride from the files it keeps.

## Releases

Push a tag `app-vX.Y.Z` that matches `phone/VERSION`. `release.yml` checks the
tag, builds the signed APK (and the Play bundle) and publishes a GitHub release, which the app's
updater reads. The signing key is in `phone/keystores/` (git-ignored) and in
the `AVINOX_KEYSTORE_B64`, `AVINOX_STORE_PASSWORD`, `AVINOX_KEY_ALIAS` and
`AVINOX_KEY_PASSWORD` Actions secrets. A fork needs its own key, its own
`applicationId`, and its own repository in `Updater.REPO` (`Updater.kt`), or
its updater offers this repository's releases.

