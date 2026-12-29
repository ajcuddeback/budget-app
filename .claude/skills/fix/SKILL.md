---
name: fix
description: Fix one bug on the short path — no feature doc, no threat model, no user-guide recapture. Reproduce it with a failing test, make the smallest fix, run the targeted tests, push, read CI, and stop and ask the owner after two failed rounds. Use for a reported bug, not a feature. Invoked as /fix <issue>.
---

# Fix a bug

The short path for one bug (issue #195). `/vertical-slice` is for features: a fix skips its feature
doc, threat model, user-guide capture and docs passes. What it keeps: a test that proves the bug,
the security review where auth, money movement or a user data boundary is touched, CI as the gate, and the owner's call when it
gets hard.

## 0. Start the clock where GitHub can see it

- Read the issue. Restate the bug in one plain sentence: what the person did, what they saw, what
  they should have seen. If you can't, ask the owner before writing anything.
- Label the issue `bug` and `status: in progress`. The watchdog pings the owner when a bug has been
  in progress 4 hours with no green pull request.
- Branch from the release branch, `claude/fix-<issue>-<topic>`, and open a **draft pull request into
  that release branch at the first push**, titled `fix(<area>): <what> (#<issue>)`. CI and the PR
  gates only see rounds that happen on a pull request.

## 1. Reproduce it with a failing test

Write the test that fails because of the bug, at the lowest level that shows it (a unit test, an
IT, a widget test). Run it and see it fail for the reason in the issue. A fix with no failing test
first is a guess.

## 2. Decide before you code, if it's a decision

If the fix needs a product or design call (which date wins, what happens when two match, whether a
figure moves money), **stop and ask the owner**. Put the question in plain words with the options
and your recommendation. Don't pick one and patch around it later; that is how #190 took 21 hours.

If the fix touches auth, money movement or a user data boundary (who may see or change which
household's data), write a short design note in the pull
request's description first (what decides, where, when it is saved) and run `security-auditor` on
the note before the code.

## 3. The smallest fix

- Change only what the bug needs. One decision lives in one place: if the same rule is made in
  several places, say so in the pull request rather than patching each copy.
- **The size cap is 20 files or 1,000 lines**, not counting tests, goldens, generated files and
  docs (`size-cap`, `docs/guides/git-style.md`). Over it, stop: split the fix, or ask the owner.
- Web and phone never drift: if the bug shows on both clients, fix both.

## 4. Run the targeted tests

```bash
tools/verify.sh changed
```

Your new test passes, and so do the tests near the change. For a frontend fix, also
`tools/ui-check.sh --serve --grep <feature>` and read the screenshots (non-negotiable 8). Don't run
the full `tools/verify.sh`: CI does, in about 20 minutes.

## 5. Push and read CI

Push, then read CI's result for that exact head SHA:
`gh api repos/{owner}/{repo}/commits/<sha>/check-runs`. A cancelled run or an older SHA is not a
result. If auth, money movement or a user data boundary was touched, `security-auditor` on the diff
is **required**, not optional: run it and post its report as a
comment on the pull request; it ends with `Security-auditor verdict: ship` or `don't ship`.

## 6. Two failed rounds, then stop

A round has failed when CI is red on a push, or the security review says don't ship. **After the
second, stop.** Don't push a third fix. Message the owner:

- the problem, in plain words;
- what you tried, and why each attempt failed;
- the options, and your recommendation.

Then wait. The `owner-call` check goes red and mentions the owner on its own; only his own
`go-ahead` label clears it, and that buys two more rounds.

## 7. Done

- CI green on the head, `owner-call` and `size-cap` green.
- One line under **Fixed** in `CHANGELOG.md`'s Unreleased, in plain words (`docs/guides/releasing.md`).
- The feature doc changes only if it described the wrong behavior; a fix usually restores what it
  says.
- No screenshot recapture. If the user guide's words are now wrong, fix the words; the images follow
  from the nightly job (`docs/guides/user-docs.md`).
- `/remember` anything that surprised you.
- Mark the pull request ready for review.
