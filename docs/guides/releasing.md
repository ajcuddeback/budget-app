# Releasing

`VERSION` at the repository root is the release, and the only place it is decided. `backend/pom.xml`,
`frontend/package.json`, `mobile/pubspec.yaml` and `mobile/lib/core/config/app_version.dart` carry
copies their tooling needs; `tools/verify.sh` fails when any of them disagrees with `VERSION`.

A Docker build exactly at the tag `v<VERSION>` reports `<VERSION>`; any other build reports
`<VERSION>+<short commit>` (`build_version` in `deploy/lib.sh`, passed by `deploy/upgrade.sh`).

Every change merged to `main` adds a line under `CHANGELOG.md`'s **Unreleased**, written for the
person running Nightjar Budget at home: what they notice, the issue number, and anything they must do.

**Screenshots are not a release step.** The user guide's pictures are redrawn from `main` by the
nightly job (`.github/workflows/userguide-nightly.yml`, ADR-0012 amended), so a release never waits
for a recapture, and the guide's screenshots may lag a release by a day. Mutation testing is not on
the release pull request either: it runs nightly and on the merge to `main`.

### Writing the notes

People skim release notes or skip them. *What's new* and *Fixed* are also shown in the app to
everyone in the household, a viewer included. So:

- **One short sentence per line**, two at most, under 200 characters: a bold name, then what you
  can now do. "**Pay a card.** Pay one or more credit cards at once." Not how it works.
- **Plain words only** under *What's new* and *Fixed*: no routes, status codes, migrations, field
  names or backticks. Technical detail goes in the PR and the feature doc.
- **Only what people notice.** At most 12 lines under *What's new* and 6 under *Fixed*. One line
  per feature, never one per server, web and phone. Developer rules and CI changes are not news.
- **Upgrading** is for the person running the server: only what they must do, or what they will
  see change, in a line each.

`tools/changelog-check.sh` enforces this for **Unreleased** and every release, and
`tools/verify.sh` runs it.

To release (the owner decides when). **Agents never tag, push a tag, or create or publish a
Release.** They prepare steps 1 and 2 as a pull request; the owner merges it, and CI does the rest
(ADR-0054).

1. Set `VERSION` and its copies to the new number. Raise the build number after the `+` in
   `pubspec.yaml` by one, so the new phone app installs over the old one. No golden changes: the
   phone's About screen and Home's "Updated to …" notice show the version, but the goldens draw a
   fixed `9.9.9` (`goldenAppVersion` in `mobile/test/goldens/golden_harness.dart`), so a bump
   redraws nothing.
2. In `CHANGELOG.md`, rename **Unreleased** to `[<version>] - <date>`, sort its lines under
   *What's new*, *Fixed* and *Upgrading*, and add a new empty **Unreleased** above it.
3. **Owner:** merge that. A push to `main` that changes `VERSION` starts
   `.github/workflows/release.yml`, which tags the merge commit `v<version>`, publishes the GitHub
   Release with that version's `CHANGELOG.md` section as its notes, and starts the APK build on the
   tag. It does nothing, with a warning, unless `VERSION` is a plain `X.Y.Z`, the copies agree,
   `CHANGELOG.md` has a `## [X.Y.Z] - YYYY-MM-DD` section, and the tag does not exist yet; and only
   for the owner's own push. It also refuses unless the `android-release` environment has a required
   reviewer, which is a mandatory one-time setup
   ([Android release signing](android-release-signing.md), step 4).
4. **Owner:** approve the APK build. It waits in Actions for the `android-release` environment's
   required reviewer: approve it only for a release you just merged, and reject anything you did not
   expect. Before approving, check that the workflow file is `release-apk.yml`; the event is
   `workflow_dispatch` started by `github-actions[bot]` (or `release` for a Release you published by
   hand); the commit is your merge commit; and the **Release** run for the merge is green. Anything
   else, reject: someone may have made the `v<version>` tag first, in which case **Release** fails
   saying the tag is on a different commit, and you delete that tag. `.github/workflows/release-apk.yml` then builds the Android app, signs it with the owner's release key
   and attaches `nightjar-<version>.apk` and its `.sha256` to the Release, where Obtainium finds
   it. It refuses a tag that is not exactly `v` plus `VERSION`, a tag not on `main`, and a Release
   that neither the owner nor `github-actions[bot]` published, and an APK whose package is not
   `app.nightjar.night_jar` (ADR-0091). Check that both files are attached
   and that the run's summary shows the certificate SHA-256 in
   [Android release signing](android-release-signing.md#release-certificate). Attach nothing else
   that ends in `.apk`: with two APKs on a Release, Obtainium asks each phone which to install.

If `release.yml` refuses (its run shows a warning saying why, such as a missing required reviewer or a denied
read of the environment), nothing is tagged: tag the merge commit by hand (`git tag -a v<version> -m v<version>`, push it)
and publish the Release as below. If it fails after making the tag, re-running it does nothing (the tag exists). Publish
the Release by hand from that tag with the notes from `tools/release-notes.sh <version>`, not marked
as a pre-release: publishing it starts `release-apk.yml` as before.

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
