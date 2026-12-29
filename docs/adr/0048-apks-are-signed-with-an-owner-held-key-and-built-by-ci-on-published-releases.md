# ADR-0048: APKs are signed with an owner-held release key and built by CI on published Releases

- **Status:** Accepted
- **Amended by:** [ADR-0054](0054-releases-are-tagged-by-ci-when-the-owner-merges-a-version-bump.md): CI
  tags and publishes the Release on the owner's merge, then starts the build on the tag with a
  dispatch; the secrets, the environment and the checks above are unchanged.
  [ADR-0091](0091-rename-to-nightjar-budget-with-a-new-phone-app-id.md): from 0.10.0 the APK is
  `nightjar-<version>.apk`, package `app.nightjar.night_jar`, signed with the same key.
- **Date:** 2026-11-30
- **Deciders:** Repository owner (GitHub Releases and Obtainium, no Play Store: issue #38); the
  workflow hardening follows CLAUDE.md's "take the secure option and note it"

## Context

Until 0.5.0 the Android release build was signed with Flutter's template default: the debug key of
whichever machine ran `flutter build apk --release`. Android installs an update only when its
signing certificate matches the installed app's, so an APK built on a different machine (a new
laptop, a CI runner) could not update a phone; the person had to uninstall, losing the app's local
state, and reinstall. The owner also had to hand an APK file to each person for every release.

The owner chose to distribute the app through the repository's GitHub Releases, installed and
updated with Obtainium, which watches a GitHub repository's releases and offers each new APK. No
Play Store listing. That needs one stable key, used for every release, and an APK attached to each
Release without a person building it by hand.

The key is the most sensitive thing this repository has ever needed: whoever holds it can make an
"update" every installed phone accepts, and the app holds a household's finances. This repository
is also worked on by agents that push branches, so anything a branch workflow can read is within
reach of a mistake or a prompt injection.

## Decision

1. **One release key, generated and held by the owner.** RSA 4096, valid 10000 days, PKCS12, made
   with `keytool` on the owner's computer and backed up in their password manager. It never enters
   the repository. `docs/guides/android-release-signing.md` is the owner's procedure.
2. **CI holds it as four environment secrets** (`ANDROID_KEYSTORE_BASE64`,
   `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD`) in a GitHub environment,
   `android-release`, restricted to `v*` tags, with a tag ruleset so only the owner makes such tags.
   The certificate's SHA-256 is a repository **variable**, `ANDROID_CERT_SHA256`: public, and what
   the build is checked against.
3. **`.github/workflows/release-apk.yml` runs only when a Release is published.** It refuses to
   build unless the repository is `ajcuddeback/budget-app`, the owner both published and ran it, the
   tag is `v` plus `VERSION`, the pubspec carries that version, and the tag is on `main`. It builds
   with the same pinned Flutter as the Mobile job, verifies the APK with `apksigner` (one signer,
   not a debug certificate, the expected SHA-256, the expected versionName and versionCode), and
   attaches `budget-owl-<version>.apk` and `budget-owl-<version>.apk.sha256` to the Release.
4. **Two jobs, so the secrets and the write never meet.** `build` names the environment and can only
   read the repository; `attach` holds no secret and is the only job with `contents: write`, used
   for `gh release upload`. Every action is pinned to a commit SHA. The keystore exists only in
   `$RUNNER_TEMP`, written under `umask 077` and removed by an `if: always()` step; passwords reach
   Gradle as environment variables; nothing echoes a secret or traces the shell.
   `tools/workflow-check.sh`, run by `tools/verify.sh` in every stage, enforces the trigger, the
   permissions, the one job and its environment, step-level secrets only, the keystore delete,
   the fail-closed certificate check, no cache in the signing job, `persist-credentials: false`
   and the pins, and proves each rule with a sabotage.
5. **Every Gradle dependency is hash-checked** (security audit of #38). While the keystore is on
   disk, any Maven artifact the build loads (the Android Gradle Plugin, Kotlin, AndroidX, the
   Flutter engine jars) runs with the passwords in its environment.
   `mobile/android/gradle/verification-metadata.xml` records the SHA-256 of every artifact the
   debug and release builds resolve, so Gradle refuses one whose bytes changed, and it is on by default (strict) once the
   file exists, in CI's Mobile job, the release workflow and every local build. `tools/verify.sh`
   fails if the file is missing or verification is turned off. **Refresh it whenever a dependency
   changes** (a Flutter, AGP, Kotlin or plugin upgrade, or a `pubspec.lock` change that brings a
   new Android plugin): in `mobile/android`, after one `flutter build apk` has generated the
   wrapper, run `./gradlew --write-verification-metadata sha256 assembleRelease assembleDebug`,
   then review the diff, which should name only the artifacts the change meant to bring in.
   The first entries were trusted on first use, from the artifacts this repository already built
   against.
6. **`build.gradle.kts` signs with the release key when all four variables are set**, fails when
   only some are (a missing secret is never a reason to fall back), and otherwise signs with the
   local debug key and prints a `WARNING`, so a self-hoster can still build their own APK without
   our key. The release workflow sets `BUDGET_OWL_REQUIRE_RELEASE_KEY`, which turns that fallback
   into a failure.
7. **Switching keys is a one-time reinstall.** Phones with a debug-signed APK sign out, uninstall
   and reinstall once from Obtainium. The 0.5.0 release notes say so.

## Alternatives considered

| Option | Why not |
| --- | --- |
| Keep handing out APKs built on the owner's machine | Every machine change strands every phone; every release is a manual build and a file sent to each person. |
| Google Play (Play App Signing) | Puts the app's distribution in a Google account and a store listing the owner chose not to have; a self-hoster's household would need Play accounts. |
| F-Droid | Builds and signs with F-Droid's own key unless reproducible builds are set up, and its review cycle sets the release date. A possible later addition, not a replacement. |
| Repository-level secrets | Readable by any workflow on any branch push. An environment limited to owner-made `v*` tags keeps the key away from branch workflows. |
| One job with `contents: write` | The write token and the signing key in the same process for the whole build. Splitting costs one artifact hand-off. |
| A third-party signing action | One more party's code with the key in its environment. Gradle's own `signingConfigs` needs nothing extra. |
| Commit an encrypted keystore | Whoever holds the decryption secret holds the key anyway, and git never forgets a weak encryption. |

## Consequences

**Good:** every release installs over the last on every phone, whatever built it. Phones update
from Obtainium without the owner sending files. Each APK has a published checksum, and the
certificate fingerprint is written down, so what Obtainium installs can be checked. The key is in
two places, both the owner's.

**Bad / costs:** the owner must keep the key safe forever: a lost key means one more reinstall on
every phone, a leaked key means anyone can make an update phones accept until every phone has
reinstalled from a new key. Obtainium checks GitHub for new releases, so a phone using it contacts
GitHub; that is Obtainium's own traffic, opt-in, and the app itself still talks only to its
household's server (ADR-0016): a self-hoster can still build and sideload their own APK. Phones that
have a debug-signed APK reinstall once. Google's developer verification for sideloaded apps (due in
the US in 2027) will need the owner registered as a verified developer with this package and key.

**Follow-ups:** the owner generates the key and creates the environment, secrets and variable before
the 0.5.0 Release (guide, steps 1 to 6), and records the fingerprint in the guide. Register as a
verified Android developer before 2027 (guide, step 10). iOS distribution is unchanged.
