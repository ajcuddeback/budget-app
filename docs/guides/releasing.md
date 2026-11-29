# Releasing

`VERSION` at the repository root is the release, and the only place it is decided. `backend/pom.xml`,
`frontend/package.json`, `mobile/pubspec.yaml` and `mobile/lib/core/config/app_version.dart` carry
copies their tooling needs; `tools/verify.sh` fails when any of them disagrees with `VERSION`.

A Docker build exactly at the tag `v<VERSION>` reports `<VERSION>`; any other build reports
`<VERSION>+<short commit>` (`build_version` in `deploy/lib.sh`, passed by `deploy/upgrade.sh`).

Every change merged to `main` adds a line under `CHANGELOG.md`'s **Unreleased**, written for the
person running Budget Owl at home: what they notice, the issue number, and anything they must do.

To release (the owner decides when; agents never tag or publish):

1. Set `VERSION` and its copies to the new number. Raise the build number after the `+` in
   `pubspec.yaml` by one, so the new phone app installs over the old one.
   The phone's About screen shows the version, so refresh its goldens:
   `flutter test --update-goldens test/goldens/household_golden_test.dart --plain-name about`.
2. In `CHANGELOG.md`, rename **Unreleased** to `[<version>] - <date>`, sort its lines under
   *What's new*, *Fixed* and *Upgrading*, and add a new empty **Unreleased** above it.
3. Merge that, then tag the merge commit: `git tag -a v<version> -m v<version>` and push the tag.
4. Create a GitHub Release from the tag, with that version's `CHANGELOG.md` section as its notes.
