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

`.github/workflows/pr-gates.yml` posts two statuses on every pull request (issue #195). They are
**tripwires that keep agents to the rules, not tamper-proof controls**: an agent that follows the
rules is stopped by them, and the owner is the only sanctioned way past either. An agent determined
to cheat could forge them (see the limits below); doing so is a breach of these rules, not a
workaround.

- **`size-cap`.** A pull request that fixes a bug may change at most **20 files or 1,000 lines**.
  Tests, goldens and other images, generated files (`mobile/lib/l10n/`, `*.g.dart`,
  `icons.generated.ts`, `tokens.dart`, lockfiles), docs and `userguide/` don't count. It counts as a
  bug fix when it is labelled `bug`, its title or branch says fix, its title names an issue
  labelled `bug` (`#190`), or it closes one (`Fixes #190`, `Fixes owner/repo#190`, or the issue's URL). A release pull request into `main`, from this repository's own
  `claude/release-X.Y.Z` branch, is not counted again. Over the cap, split the fix, or
  stop and ask the owner: only his own `size-ok` label lets it through. A pull request from
  `userguide/nightly` fails `size-cap` if it changes anything but `userguide/images/*.png` and the
  manifest.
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
either label. This is a **policy line, not a mechanism**: a label applied with `gh` from the owner's
own machine, with his own credentials, looks exactly like the owner, because it is his account.
Only the Claude app's attribution can be told apart.

The workflow runs on `pull_request_target`, `workflow_run` and `issue_comment`, so the copy that
judges a pull request is the base branch's, never the pull request's. It never checks out or runs
code, and `tools/workflow-check.sh` refuses a privileged trigger that does, and any other workflow
that grants itself `statuses: write`. What it cannot stop, and why these are tripwires:

- **A status made with `GITHUB_TOKEN` comes from the same source as any workflow's.** A pull
  request's own workflow, edited to grant `statuses: write`, could post `size-cap: success`, and a
  ruleset that requires the status from "GitHub Actions" can't tell the difference. workflow-check
  flags the edit in review; it does not prevent it.
- **A pull request into a `claude/release-*` branch is judged by that branch's copy** of the
  workflow, which an agent can push to directly.

Real enforcement needs two things the owner sets up (#195): a **dedicated GitHub App** that posts
the two statuses, its private key held in a GitHub **environment whose deployment branches are
limited to `main`** (so no pull request's workflow can read it), with the rulesets requiring the
statuses from that app alone; and a **ruleset on `claude/release-*`** that requires a pull request
and the same statuses, so a fix can't reach a release branch without passing them.

## Definition of done

- [ ] `tools/verify.sh changed` run locally, and CI's full gate green on the pushed head — read, not assumed
- [ ] Tests cover the new behavior, including the mandatory auth tests in `testing-style.md`
- [ ] Feature doc created or updated **in this change**
- [ ] UI change? `tools/ui-check.sh` run and its screenshots read
- [ ] User-visible? Guide words and capture spec written or updated in `userguide/`, from the running app (screenshots follow nightly)
- [ ] Decisions worth keeping are in an ADR or `docs/memory/`
- [ ] No secrets, no new `any`, no disabled security controls
- [ ] Migration added if the schema changed, and it is append-only
