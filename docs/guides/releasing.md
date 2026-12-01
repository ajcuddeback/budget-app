# Releasing

`VERSION` at the repository root is the release, and the only place it is decided. `backend/pom.xml`,
`frontend/package.json`, `mobile/pubspec.yaml` and `mobile/lib/core/config/app_version.dart` carry
copies their tooling needs; `tools/verify.sh` fails when any of them disagrees with `VERSION`.

A Docker build exactly at the tag `v<VERSION>` reports `<VERSION>`; any other build reports
`<VERSION>+<short commit>` (`build_version` in `deploy/lib.sh`, passed by `deploy/upgrade.sh`).

Every change merged to `main` adds a line under `CHANGELOG.md`'s **Unreleased**, written for the
person running Budget Owl at home: what they notice, the issue number, and anything they must do.

To release (the owner decides when). **Agents never tag, push a tag, or create or publish a
Release.** They prepare steps 1 and 2 as a pull request; the owner does the rest.

1. Set `VERSION` and its copies to the new number. Raise the build number after the `+` in
   `pubspec.yaml` by one, so the new phone app installs over the old one.
   The phone's About screen and Home's "Updated to …" notice show the version, so refresh their
   goldens: `flutter test --update-goldens test/goldens/household_golden_test.dart --plain-name about`
   and the same with `--plain-name whats-new`.
2. In `CHANGELOG.md`, rename **Unreleased** to `[<version>] - <date>`, sort its lines under
   *What's new*, *Fixed* and *Upgrading*, and add a new empty **Unreleased** above it.
3. **Owner:** merge that, then tag the merge commit on `main`: `git tag -a v<version> -m v<version>`
   and push the tag.
4. **Owner:** publish a GitHub Release from the tag, with that version's `CHANGELOG.md` section as
   its notes, not marked as a pre-release.
5. Publishing the Release starts `.github/workflows/release-apk.yml`, which builds the Android app,
   signs it with the owner's release key and attaches `budget-owl-<version>.apk` and its `.sha256`
   to the Release, where Obtainium finds it. It refuses a tag that is not exactly `v` plus `VERSION`,
   a tag not on `main`, and a Release anyone but the owner published. Check that both files are
   attached and that the run's summary shows the certificate SHA-256 in
   [Android release signing](android-release-signing.md#release-certificate).

**Gradle dependency verification.** Every Android build checks each Maven artifact against
`mobile/android/gradle/verification-metadata.xml` (ADR-0048), because the release build runs with
the signing key on disk. When a change upgrades Flutter, the Android Gradle Plugin or Kotlin, or
brings in a new Android plugin, the build fails with "Dependency verification failed" until the
file is refreshed, in the same change: in `mobile/android`, after one `flutter build apk` has
generated the wrapper, run
`./gradlew --write-verification-metadata sha256 assembleRelease assembleDebug`, then read the diff:
it should add only what the change meant to bring in. Never turn verification off to get past it.

The key, the GitHub environment and secrets it needs, how to check an APK, and the one-time
reinstall for phones that had a debug-signed build are in
[Android release signing](android-release-signing.md) (ADR-0048).
