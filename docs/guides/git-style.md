# Git and Review Style

## Branches

`claude/<topic>` for agent work, `feat/<topic>` / `fix/<topic>` otherwise. Never commit to `main`.

## Commits

Conventional Commits:

```
feat(transactions): add transfer between accounts

Transfers are a linked pair of transactions sharing a transferGroupId,
so reporting can exclude them from income and expense totals.

Refs: docs/features/transfers.md
```

Types: `feat` `fix` `refactor` `test` `docs` `chore` `perf` `build` `ci`.

- Subject in the imperative, under 72 characters, no trailing period.
- The body explains **why**, not what — the diff already shows what.
- One logical change per commit. Formatting-only changes go in their own commit so review diffs
  stay readable.
- Reference the feature doc or ADR when there is one.

## What never gets committed

- Secrets, keys, tokens, `.env` files, real connection strings.
- `node_modules/`, `target/`, build output, IDE files.
- Commented-out code. Git remembers; the file shouldn't.
- A migration that edits a previously merged migration.

## Pull requests

A PR includes:

1. What changed and why, in a sentence or two.
2. A link to the feature doc or ADR.
3. **Security notes** — what this touches in the security model, and what you verified.
   "None" is a valid answer when it's genuinely none.
4. Evidence: the CI run, or the specific tests that prove the behavior.

## PR gates

`.github/workflows/pr-gates.yml` posts two statuses on every pull request (issue #195). Neither can
be argued around, and the owner is the only way past either.

- **`size-cap`.** A pull request that fixes a bug may change at most **20 files or 1,000 lines**.
  Tests, goldens and other images, generated files (`mobile/lib/l10n/`, `*.g.dart`,
  `icons.generated.ts`, `tokens.dart`, lockfiles), docs and `userguide/` don't count. It counts as a
  bug fix when it is labelled `bug`, its title or branch says fix, or it closes an issue labelled
  `bug`. A release pull request into `main` is not counted again. Over the cap, split the fix, or
  stop and ask the owner: only his own `size-ok` label lets it through.
- **`owner-call`.** Red after **two failed CI rounds** (two different pushes whose CI failed; a
  cancelled run doesn't count) or **two "don't ship" security reviews**, counted since the owner's
  last `go-ahead` label. It @-mentions the owner once. Stop and wait for him: don't push again.
  A security review is counted from a comment with a line
  `Security-auditor verdict: don't ship` (the `security-auditor` agent ends every report with one).

**The bug time-box.** `.github/workflows/watchdog.yml` checks every hour for open issues labelled
both `bug` and `status: in progress`. Four hours after `status: in progress` was added with no green
pull request for the issue, it comments once, mentioning the owner, and again every 4 hours. A pull
request is the issue's when its title names it (`#190`) or its description closes it (`Fixes #190`).
So label a bug `bug` when you triage it, and name the issue in the fix's pull request.

**Owner-only labels.** Agents act on GitHub as the owner's account, through the Claude app, so a
`size-ok` or `go-ahead` counts only when the owner applied it himself, in his browser or with his own
`gh`. The gate rejects a label whose event shows `performed_via_github_app`. An agent never applies
either label.

The workflow runs on `pull_request_target`, `workflow_run` and `issue_comment`, so the copy that
judges a pull request is the base branch's, never the pull request's. It never checks out or runs
code, and `tools/workflow-check.sh` refuses a privileged trigger that does, and any other workflow
that could post a status. Two limits remain, and closing them is the owner's ruleset work (#195): a
pull request into a `claude/release-*` branch is judged by that branch's copy of the workflow, and
a workflow edited on a pushed branch could post the same status names. So the rulesets should
require both statuses, and pin this workflow to `main` where they can.

## Definition of done

- [ ] `tools/verify.sh changed` run locally, and CI's full gate green on the pushed head — read, not assumed
- [ ] Tests cover the new behavior, including the mandatory auth tests in `testing-style.md`
- [ ] Feature doc created or updated **in this change**
- [ ] UI change? `tools/ui-check.sh` run and its screenshots read
- [ ] User-visible? Guide words and capture spec written or updated in `userguide/`, from the running app (screenshots follow nightly)
- [ ] Decisions worth keeping are in an ADR or `docs/memory/`
- [ ] No secrets, no new `any`, no disabled security controls
- [ ] Migration added if the schema changed, and it is append-only
