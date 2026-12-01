# ADR-0054: Releases are tagged by CI when the owner merges a version bump

- **Status:** Accepted
- **Date:** 2026-12-01
- **Deciders:** Repository owner (asked for Release Please; chose this instead); security
  constraints from ADR-0048

## Context

A release needed three manual steps after the owner merged the release pull request: tag the merge
commit, publish a GitHub Release with the CHANGELOG section as its notes, and wait for
`release-apk.yml` to build the APK. Agents already prepare the version bump and the CHANGELOG
(`docs/guides/releasing.md`); the owner wanted the merge to be the only manual step.

The workflow that signs the APK sits next to the owner's release key (ADR-0048), so whatever
automates the steps before it must not widen who can reach the key. Two GitHub behaviours shape the
design: a Release made with `GITHUB_TOKEN` does not start `release: published` workflows, and the
`android-release` environment hands its secrets only to runs on a `v*` tag.

## Decision

1. **`.github/workflows/release.yml` runs on a push to `main` that changes `VERSION`.** Its job
   runs only for the owner (`github.actor`) in `ajcuddeback/budget-app`. Otherwise it does nothing,
   successfully. It also does nothing, with a warning, unless `VERSION` is a plain `X.Y.Z`, every
   copy agrees (`tools/version-check.sh`, the check `tools/verify.sh` runs), `CHANGELOG.md` has a
   non-empty `## [X.Y.Z] - YYYY-MM-DD` section (`tools/release-notes.sh`), and the tag `vX.Y.Z` does
   not exist, so a re-run is safe.
2. **It tags the pushed commit and publishes the Release with `GITHUB_TOKEN` alone.** An annotated
   tag `vX.Y.Z` on `github.sha`, then a published, non-prerelease Release whose notes are exactly
   that CHANGELOG section. The job holds `contents: write` and `actions: write`, nothing else, and
   reads no secret but `GITHUB_TOKEN`.
3. **It starts the APK build with a `workflow_dispatch` on the tag.** `release-apk.yml` accepts a
   dispatch only when the run's ref is a tag, equal to `v` plus `VERSION`, on `main`, with a
   published non-prerelease Release made by the owner or `github-actions[bot]`, started by the
   owner or `github-actions[bot]`. The run's ref is the tag, so the `android-release` environment
   keeps its `v*`-only rule. The four signing secrets stay in the one `build` job.
   `release: published` still works for an owner who publishes by hand.
4. `tools/workflow-check.sh` enforces the above, with a sabotage for each rule.

## Alternatives considered

| Option | Why not |
| --- | --- |
| Release Please | It writes the changelog from commit messages, where ours is written for the person running Budget Owl; it cannot raise the pubspec build number the phone needs; and the Releases it makes with `GITHUB_TOKEN` cannot start the APK workflow without a PAT. |
| A personal access token, so the Release starts `release-apk.yml` itself | A long-lived credential able to write to the repository, stored next to the signing key's workflow. A dispatch with the run's own token needs none. |
| Allow `main` in the `android-release` environment | Any workflow on `main` could then read the signing key, not only a run on an owner-approved tag. The tag ref is what the environment's rule is for. |
| Keep tagging and publishing by hand | Two manual steps that only restate what the merge already decided. |

## Consequences

**Good:** merging the release pull request is the whole release: tag, Release with notes, signed
APK on it. No new credential, and the key is reachable from exactly the runs it was before.

**Bad / costs:** a merge of a `VERSION` change by the owner is now irreversible in effect: it
publishes. A bad release is fixed with a new version, not a re-tag. `release.yml` creates a `v*`
tag, so a tag ruleset that restricts creation must let that run through (see
`docs/guides/android-release-signing.md`, step 4). If the tag exists but the Release step failed,
the re-run is a no-op and the owner publishes the Release by hand, which still builds the APK.

**Follow-ups:** the owner checks the tag ruleset once.
