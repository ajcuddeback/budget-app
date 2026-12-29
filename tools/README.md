# tools/

| Script | Purpose |
|---|---|
| `verify.sh` | **The gate.** Build, lint, test, scan, doc checks, both stacks. Run before claiming anything is done. |
| `changed.sh` | What `verify.sh changed` runs for a diff, and why each test was picked. A fast inner loop's guess, never the gate. |
| `ci/shards.mjs` | CI's sharding: which tests each shard runs, and the guard that every test ran exactly once. See `docs/guides/testing-style.md`. |
| `dev-up.sh` | Start local PostgreSQL in Docker for development. |
| `ui-check.sh` | Drive the running UI in a real browser, screenshot it for agent review, and check accessibility, console errors, and layout. See [`ui/README.md`](ui/README.md). |
| `userguide-capture.sh` | Capture annotated screenshots for the customer-facing guide in `userguide/`. |
| `userguide-check.sh` | Find user-guide screenshots that are missing, orphaned, or older than the UI they show. |
| `migration-check.sh` | Every migration matches its line in the grow-only `db/migration-versions.txt`; `--add` records a new one. |
| `userguide-nightly.sh` | The nightly recapture: every screenshot from `main`, keeping the manifest entries of unchanged images, then the list of what changed. |
| `update-skills.sh` | Refresh the vendored third-party agent skills (Angular's) and show the diff to review. |
| `promo.sh` | Make the promo video from the demo household's screens. See [`promo/README.md`](promo/README.md). |

## verify.sh

```bash
tools/verify.sh            # everything
tools/verify.sh backend    # backend only
tools/verify.sh frontend   # frontend only
tools/verify.sh changed    # a fast inner loop: only the tests the diff from origin/main touches
```

`changed` prints what it picked and why, and falls back to a whole stage when a path could affect
any test. It can still miss one; CI runs everything, and the plain gate is what "done" means.
CI also calls stage parts (`--part checks`, `--part tests --shard I/N`, `--merge`) to run the
slow suites in shards; a laptop has no need of them.

It degrades gracefully: stacks that don't exist yet are reported as **skipped**, not passed,
and integration tests skip with a warning when Docker isn't available (ADR-0009).

**A skip is not a pass.** The summary says so, and so should you when reporting results.

Exit code is `0` only if nothing failed.

## Local database credentials

`dev-up.sh` uses fixed, non-secret local credentials (`budget`/`localdev`). They exist only on a
developer machine. Real environments read credentials from the environment with no fallback
default — see `docs/architecture/security-model.md`.
