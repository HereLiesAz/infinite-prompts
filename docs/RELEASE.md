# Releasing the Android app

**Pushes to `main` currently publish automatically.** `android-github-release.yml` runs on any push to `main` touching `android/`, `shared/`, `app/`, `creativity/`, `vendor/` or `version.properties`, and publishes a signed APK prerelease without waiting for CI. Treat every such merge as a release. This contradicts the rule in [AGENTS.md](../AGENTS.md) (no release before the launch is walked through on a device).

The trigger lives in `HereLiesAz/workflows` (`registry/<repository-id>/`), so editing the tracker here changes nothing: there it must either require this repository's CI to pass or drop the push trigger. The only in-repo guard is that a signed `assembleRelease`/`bundleRelease` runs the unit tests first; whether the central workflow builds through those tasks has not been checked. Play and desktop releases were not observed to publish on their own.

## Who does what

| Piece | Where |
| --- | --- |
| Build, version and signing wiring | this repository: `android/app/build.gradle.kts`, `version.properties` |
| Release automation (build, sign, publish) | `HereLiesAz/workflows`: `android-github-release.yml`, `android-play-release.yml`; requested in `.github/workflow-request.yml` |
| Release profile (what to build, where the outputs are) | in `HereLiesAz/workflows`; the Play profile was staged at `release-requests/pending/`. The GitHub prerelease profile is evidently live (18 releases), which was not checked in the controller |

## Contract with the central workflows

- **Version.** `version.properties` (`versionMajor.versionMinor.versionPatch.versionBuild`) is the only source. The workflows pass `-PversionCodeOverride` (a number above every code Play holds) and `-PversionNameOverride` (`a.b.c.d`); a bad value fails the build. A local build uses `versionBuild` (at least 1) as the code.
- **Signing.** The workflow writes the key file to `app/keystore.jks` and sets `KEYSTORE_FILE`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` and `KEY_PASSWORD` for the build step. The build signs the release type with them and fails if `KEYSTORE_FILE` names a missing file. Nothing from the repository `app/` directory is packaged, so the key file cannot end up in the APK. Without those variables a release build is unsigned (CI smoke builds are).
- **Central names used (all existing; none new).** `KEYSTORE_RAW` (or `KEYSTORE_PRIVATE` plus `KEYSTORE_CHAIN`), `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`, and for Play `PLAY_SERVICE_ACCOUNT_JSON`. Az confirmed the Play app and keystore exist; that each of these is present in the central repository is unverified from here.
- **Outputs.** `android/app/build/outputs/apk/release/*.apk` and `android/app/build/outputs/bundle/release/*.aab`. Application ID and Play package name: `com.hereliesaz.infiniteprompts`.

## CI evidence before a release

`android-release-smoke` in `ci.yml` builds the unsigned release APK and AAB (R8 is off, see `build.gradle.kts`) on every change. It does not prove the app runs: no device or emulator has run this build.

## Not yet verified

- Anything on a real device: sign-in per provider, the probe and send path, memory use. See the checklist in [ANDROID.md](ANDROID.md).
- Native inference on arm64 (see [KMP.md](KMP.md)).

# Releasing the desktop app

A desktop release is meant to happen only when Az says so. The gate added for Android does not cover it.

| Piece | Where |
| --- | --- |
| Build, version and packaging wiring | this repository: `desktop/build.gradle.kts` (Compose `nativeDistributions`), `version.properties` |
| Release automation (build on Windows, macOS and Linux, publish) | `HereLiesAz/workflows`: `multi-platform-app-release.yml`; requested in `.github/workflow-request.yml` |
| Release profile (matrix, build commands, artifacts) | staged in `HereLiesAz/workflows` at `release-requests/pending/infinite-prompts-desktop-release.json`; copied to the live path only on approval |

- **Version.** `version.properties` is the only source. The workflow passes `-PversionNameOverride=$RELEASE_VERSION` (`a.b.c.d`); a bad value fails the build. Installers carry `a.b.c` (MSI and DEB limit); the `.dmg` shows `1.b.c` while `a` is 0. The release tag and title carry all four parts.
- **Outputs.** `desktop/build/compose/binaries/main/{msi,dmg,deb}/*`.
- **Unsigned.** No Windows, Apple or Linux package signing exists yet. Releases are prereleases and say so; SmartScreen and Gatekeeper warn on first run. Signing is a separate decision (certificates, notarization).
- **First launch** downloads Chromium (about 100 MB) from the KCEF release host into the user's data directory.
- **CI evidence.** `desktop-test` (compile and unit tests) and `desktop-package-smoke` (`.deb`) in `ci.yml` passed on PR 24; neither starts the app.
- **Not yet verified.** A launch on any OS, `.msi` and `.dmg` builds, and everything in [DESKTOP.md](DESKTOP.md) under "Verified and not".

## Root `gradlew` stub

The central Android workflows run `chmod +x gradlew` at the repository root, but the Gradle project is in `android/`. The root `gradlew` is a two-line stub that delegates to `android/gradlew`; it exists only to satisfy that step. The release profile's build command still runs `cd android && ./gradlew`.
