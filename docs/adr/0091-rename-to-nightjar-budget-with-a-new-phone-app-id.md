# ADR-0091: Rename to Nightjar Budget, with a new phone app id; the server, its data and its names stay

- **Status:** Accepted
- **Date:** 2026-12-29
- **Deciders:** Repository owner (the name, both app ids, the launcher label, what stays); agent
  (the switch-over, the release checks)
- **Amends:** [ADR-0048](0048-apks-are-signed-with-an-owner-held-key-and-built-by-ci-on-published-releases.md)
  (the APK's file name and package; the key, the environment and the other checks are unchanged)

## Context

The Android app has been `app.budgetowl.budget_owl` since it was first built, and from 0.5.3 every
APK on GitHub Releases has been signed with one owner-held key (ADR-0048). Obtainium installs and
updates it.

Google's developer verification for apps installed outside the Play Store reaches the United States
in 2027; after that a phone may refuse or warn about an app whose package is not registered to a
verified developer (`docs/guides/android-release-signing.md`, step 10). When the owner registered,
Google refused `app.budgetowl.budget_owl` as "already seen": the package name is not ours to
register. "Budget Owl" is also the name of several other budgeting products, so the name was never
going to be distinctively ours.

Android installs an update only from an APK with the **same package and the same certificate** as
the installed app. A different package is a different app, whatever its name or signature. There
is no way to move an installed app to a new package: every phone installs the new one afresh.

The live instance runs on `main` and upgrades in place (CLAUDE.md, rule 11). Its Docker Compose
project is named `budget-owl`, and Compose names the volumes after the project: renaming the project
would start the stack against new, empty volumes, and the household's data would look lost.

## Decision

The product is renamed **Nightjar Budget** in 0.10.0. The phone app takes new, permanent ids:

- **Android:** package `app.nightjar.night_jar` (`applicationId` and `namespace`), registered with
  Google's developer verification (a limited-distribution account) with the **same release
  certificate**, SHA-256 `87:3B:E8:…:CB:D3`. No new key, no new secret. Name under the icon:
  **Nightjar** (the full name is cut off under an icon).
- **iOS:** bundle id `app.nightjar.nightjar` (iOS allows no underscore); display name **Nightjar**.
- The Dart package is `nightjar`, and the app's own method channels are `app.nightjar/*`. Both
  are internal to one build, so this is a mechanical rename that leaves no owl name in the code.
- Releases attach `nightjar-<version>.apk` and its `.sha256`, and nothing else ending in `.apk`.
  `release-apk.yml` now also refuses an APK whose package is not `app.nightjar.night_jar`, beside
  its certificate check; the `android-release` approval gate is unchanged.

**What deliberately keeps the old name:** the repository; the Compose project `budget-owl` and its
volumes; the database and its roles (`budgetowl`, `budgetowl_app`); the `com.budgetowl` Java
packages; every environment variable (`BUDGETOWL_*`, `BUDGET_OWL_*`, including
`BUDGET_OWL_REQUIRE_RELEASE_KEY`); the server's problem-type URIs (`https://budgetowl.app/errors/…`,
part of the API); the web's cookie and `localStorage` keys; and the phone's secure-storage keys and
Application Support file names (`budget_owl.*`). None of these is seen by a household member, and
renaming any of them either breaks an upgrade (volumes, database, env files, cookies), breaks a
client a release behind (the API), or buys nothing (the phone's keys are private to each install).

**The switch-over, once per phone.** Obtainium compares the package of each APK it downloads with
the app it tracks and refuses a different one (*"Downloaded package ID does not match existing app
ID"*), deliberately, so a release cannot swap in another app. A phone's existing Budget Owl entry
therefore stops at 0.9.1. The household adds the same repository to Obtainium again: on adding,
Obtainium reads the package from the downloaded APK, finds no app with that id, and adds Nightjar as
a new app. They install it, connect to the same server and sign in, then sign out of Budget Owl,
uninstall it and remove it from Obtainium. The server keeps everything; the phone's own choices
start fresh. The steps are `userguide/features/move-to-the-nightjar-app.md`.

## Alternatives considered

| Option | Why not |
|---|---|
| Keep `app.budgetowl.budget_owl` and stay unregistered | From 2027 phones may refuse or warn about an unregistered app; every household would hit that at once, with no fix then but this same switch. |
| Ask Google to reconsider `app.budgetowl.budget_owl` | "Already seen" means the name is held or claimed elsewhere; there is nothing of ours to prove, and waiting leaves 2027 closer. |
| New package, keep the name Budget Owl | The rename costs every phone one reinstall either way; doing it once, with a name no other product uses, avoids a second one. |
| Ship both APKs in 0.10.0 (a last Budget Owl build and Nightjar) | Obtainium asks which APK to install when a release has two, and a tracked Budget Owl entry offered both would keep updating the old app and never move. One APK makes the move happen once and plainly. |
| A last Budget Owl release that tells people to switch | Adds a release and a screen for one message; the release notes and the user guide say it, and an old entry's error in Obtainium points at the release. |
| Rename the Compose project, volumes, database and Java packages too | The project and volume names decide where the data is: a rename makes an upgraded instance start empty. The database, env and Java names are never seen by a household member and would make every self-hoster edit their `.env`. |
| Rename the phone's storage keys | Each install's keys are private to it, and a new install starts empty anyway; a rename would touch every storage test for no gain. |
| `app.nightjar.nightjar` on Android too | The owner registered `app.nightjar.night_jar` with Google; the Android id must be exactly what is registered. |

## Consequences

**Good:** the Android package is registered to the owner with the existing key before Google's 2027
deadline. The data on the server, the server's upgrade path and every self-hoster's configuration
are untouched. Release CI now checks the package as well as the certificate, so an APK built with
the wrong id cannot be attached. No owl name is left in the phone's code or its build ids.

**Bad / costs:** every Android phone installs the app once more, by hand, and loses what it kept for
itself: the server address and sign-in, the cached household, the theme, the **Card reminders**
switch, the **Leave it** and **Not yet** answers and the accounts last paid from. A phone that skips
the switch stays on Budget Owl 0.9.1 and gets no further fixes. The two names now coexist: the
product says Nightjar Budget, while the code, database and Compose stack say Budget Owl, which a new
contributor has to learn (this ADR is where they find out why). Google's registration was still
**In Review** when 0.10.0 was prepared; if it is refused, this ADR's premise needs revisiting before
the next release. iOS, built by the owner in Xcode, is also a new app on each iPhone.

**Follow-ups:** record Google's answer in `docs/guides/android-release-signing.md`. Never change
`app.nightjar.night_jar` or the release key again without a new ADR.
