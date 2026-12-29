---
name: verify
description: Run the gate — the changed tests locally, then the full tools/verify.sh in CI — and report honestly. Use before claiming any work is done. Invoked as /verify.
---

# Verify

The full `tools/verify.sh` is the definition of done, and CI is where it runs. CI shards it across
about 25 jobs and finishes in about 20 minutes. One machine takes about 2½ hours, and parallel
sessions queue behind a single lock (CLAUDE.md non-negotiable 7).

## Run it

1. **Locally:** `tools/verify.sh changed`. It runs the tests your diff touches, every unit and
   architecture test, and the repository, docs and changelog checks. For a frontend change, also
   run `tools/ui-check.sh --serve` and read the screenshots (non-negotiable 8).
2. **Push**, then get CI's full run on that exact head:
   - CI runs on every push to a pull request, so push to the release's PR branch. Open that PR as
     a draft early to get CI; there is one PR per release (`docs/guides/releasing.md`).
   - A session token can't dispatch the workflow (403). The owner can run it on any branch from
     the Actions tab.
3. **Read the result** for that head SHA:
   `gh api repos/{owner}/{repo}/commits/<sha>/check-runs`. Green means every job succeeded.
   - A cancelled run, which a newer push causes, is not a pass. Neither is a run on an older SHA.
   - A failing job means you fix the cause and push again.

Running the full `tools/verify.sh` locally is still fine when CI can't be reached.

Backend integration tests need Docker (Testcontainers, ADR-0009). If Docker isn't available the
script says so and skips them. A skip is **not** a pass, and reporting it as one is the exact
failure this skill exists to prevent.

## Then check what the script can't

- **Feature doc updated** in this same change, if behavior changed.
- **Mandatory tests present** for any new endpoint — `401` unauthenticated, `404` for another
  user's resource, `400` on invalid input, `403` on missing CSRF for state-changing routes.
  See `docs/guides/testing-style.md`.
- **Nothing disabled to get green.** A passing suite with a skipped test, a widened query, or a
  disabled security control is a worse outcome than a red one.
- **Decisions recorded** — `/adr` or `/remember`.

For anything touching auth, money movement, or data boundaries, run the `security-auditor`
agent as well. The script checks that code compiles and tests pass; it does not check that the
authorization logic is correct.

## Reporting

State what actually happened.

- Passed → say so plainly, and name what ran.
- Failed → show the real output and either fix it or say precisely what's broken and why.
- Skipped → say it was skipped and why. Never fold a skip into "passed".

Never report a suite as green without having seen it pass, locally or as CI's run on that SHA, in this session.
