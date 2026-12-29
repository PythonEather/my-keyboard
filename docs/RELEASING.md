# Releasing

1. Raise `versionCode` and `versionName` in `app/build.gradle.kts`.
2. Add `release-notes/<version>.md`. It is shown to users on the release page and the update card.
3. Push to `main`. The **Release APK** workflow builds the APK and creates the GitHub release. If that release already exists, nothing happens.

A `versionName` containing `alpha` or `beta` becomes a pre-release. Any other becomes the latest release.

## By hand

In **Releases → Draft a new release**, tag `v<version>`, attach the APK and publish. The APK name must end in `.apk` and must not contain `debug` or `unsigned`.

## Signing

GitHub builds use `signing/ci-debug.keystore`, so a newer build installs over an older one.
