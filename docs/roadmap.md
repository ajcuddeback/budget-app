# Roadmap

Order matters: each slice depends on the ones above it. Every slice is **vertical** — database
through API through UI, tested and shippable — never a horizontal "build all the entities" phase.

Use `/vertical-slice` to work one.

**The designs lead.** Slices below are derived from `design/` — the canvas is the statement of
what the product is, and this order is how it gets built. Where a slice has no feature doc yet,
write one from the designs first (`/feature-doc`), not from imagination.

| # | Slice | Depends on | Status |
|---|---|---|---|
| 0 | AI harness, docs, style guides | — | **Done** |
| 0b | UI validation harness (Playwright + axe) | 0 | **Done** |
| 0c | User-guide capture + `user-docs` agent | 0b | **Done** |
| 0d | Product direction: self-hosted, households, mobile (ADR-0016–0021) | 0 | **Done** |
| 0e | Designs imported; docs reconciled to them | 0d | **Done** |
| 1 | Backend + frontend skeletons, design tokens, Compose packaging, **the CI gate built for real** | 0e | **Done** |
| 2 | [Authentication & households](features/authentication-and-households.md) | 1 | **Done** |
| 3 | [Accounts](features/accounts.md) (money containers) | 2 | **Done** |
| 4 | [Categories](features/categories.md) + defaults on household creation | 2 | **Done** |
| 5 | [Transactions](features/transactions.md) (create, list, edit, delete) | 3, 4 | **Done** |
| 6 | **[Envelopes](features/envelopes.md)** — set an amount, log against it, fully unsynced | 4, 5 | **Done** |
| 7 | **[Bills & Income](features/bills-and-income.md)** — the scheduled page | 5 | **Done** (charge mapping deferred to 16) |
| 8 | [Transfers](features/transfers.md) between accounts | 5 | **Done** |
| 9 | **[Admin console](features/admin-console.md)** — the instance the operator runs | 2 | **Done** |
| 10 | **[Debt plan & debt detail](features/debt-plan.md)** — terms solver, payments, strategies | 7 | **Done** |
| 11 | [Goals](features/goals.md) | 5 | **Done** |
| 12 | [File import](features/file-import.md) (CSV / OFX / QIF), plus the manual "these two rows are one transfer" ledger action | 5, 8 | **Done** |
| 13 | **[Reporting & insights](features/reporting.md)** — income and spending, where it went, CSV | 5, 7 | **Done** |
| 14 | **[Weekly check-in](features/weekly-check-in.md)** — the four-step pass | 6, 7, 10, 11 | **Done** |
| 15 | **[Mobile app (Flutter)](features/mobile-app.md)** — every screen, Android and iOS | 2–14 | **Done** (device checks pending) |
| 15b | **[Deployment-ready: install, back up, restore, upgrade](features/deployment.md)** — tested restore, upgrade and rollback, a Proxmox VM | 1, 9 | In progress |
| 16 | **[Bank connections](features/bank-connections.md)** — pluggable providers, SimpleFIN first | 12 | Specced |
| 17 | AI insights / Owl chat (opt-in, local-first) | 13 | Planned |

Reconciliation is not part of slice 13 and has no slice yet ([reporting.md](features/reporting.md), decision 12).

## Why this order

**Envelopes (6) come before bills (7), and both come before everything clever.** Envelopes are
the thing a spreadsheet genuinely cannot do — a set amount with a remaining figure that updates
as you log against it, instead of a column you total at month end. They need nothing connected,
which makes them the first slice that is useful to somebody on day one.

**The admin console (9) is a product surface, not a chore.** Nightjar Budget is software people run
themselves; the person running it needs to see whether it is healthy, invite their household,
take a backup and restore it. It sits after auth because it administers users, and early because
an instance nobody can operate is not self-hostable. It also carries the first-run
acknowledgement that gates account connections (ADR-0020) — so connections (16) cannot ship
before it.

**The weekly check-in (14) is late on purpose.** It is a pass over everything else — income,
categorization, bills, allocation — so every one of those has to exist and be trustworthy first.
Built early it would be a wizard over empty tables.

**CI is built in slice 1, properly, and grows with the code.** What exists today runs secret
scanning and CodeQL against a repository with no application in it — it proves the workflow file
is valid, not that the code is sound. Every check below is cheap to add while there is one class
to fix and expensive once there are four hundred, so they go in as the code they check appears,
not "eventually":

| Check | Backend | Frontend | From |
|---|---|---|---|
| Build | `mvn verify` | `ng build` | slice 1 |
| Format / lint | Spotless | ESLint + Prettier | slice 1 |
| Unit tests | JUnit | Vitest | slice 1 |
| Integration tests + migrations | Testcontainers, real Postgres (ADR-0009) | — | slice 1 |
| Coverage thresholds | JaCoCo | Vitest c8 | slice 1 |
| Architecture rules | ArchUnit (ADR-0024) | — | slice 1 |
| Static analysis / code smells | SpotBugs + PMD | ESLint rulesets | slice 2 ✓ |
| Dependency vulnerabilities | OWASP dependency-check | `npm audit` | slice 1 |
| Container image scan | Trivy on the published images | slice 1 (with Compose) |
| Mutation testing | PIT (ADR-0024) ✓ | Stryker — **not wired** | slice 2 |
| Secret scanning | gitleaks | ✓ already |
| SAST | CodeQL | ✓ already |
| UI validation + a11y | Playwright + axe (ADR-0011) | ✓ already |

**The jobs below are required status checks on `main`.** The branch ruleset names each one as a
literal string, which creates a trap: **renaming a job in `ci.yml` does not rename the rule.** The
ruleset then waits forever for a check that will never report, and the pull request blocks with
"Expected — waiting for status" rather than failing with a reason. Rename in both places, in the
same change. The required set is:

`Backend` · `Frontend` · `Packaging` · `Dependency vulnerabilities` · `UI validation` ·
`Secret scan` · `CodeQL (javascript-typescript)` · `CodeQL (java-kotlin)` · `CodeQL (actions)`

`Mutation testing` is **no longer a required check** (issue #195). It runs nightly on `main`, on
every push to `main` and on a dispatch, never on a pull request. On a pull request its job is
skipped, which GitHub counts as passing, so it does no harm while it is still in the ruleset; the
owner removes it there. A mutation failure shows on `main` the next morning, not on the PR.

Adding a job means adding it to the ruleset too, or it runs and nobody is required to care.
`Backend`, `UI validation` and `Mobile` are aggregates since ADR-0084: their suites run in shard
jobs (`Backend ITs (1/6)` and so on), which are deliberately **not** in the ruleset, and the
aggregate fails unless every shard succeeded and every test ran exactly once. Changing the shard
count needs no ruleset change; `tools/workflow-check.sh` refuses an aggregate that could pass by
being skipped.
`Mobile` (the phone app's gate: `tools/verify.sh mobile` on a pinned Flutter release, Android
debug APK included) was added to `ci.yml` on 2026-11-28 and is **not yet in the ruleset**; the
repository owner adds it there, then moves it into the list above.

Docker is required on the runner and a missing one fails the job rather than skipping the tests it
would have run — `tools/verify.sh` distinguishes "not built yet" from "should have run and could
not", and CI makes the second fatal. A red PR is the point: tests and coverage failing must block
the merge.

**Slice 1 now includes the Compose packaging.** Under ADR-0016 the deployable unit is a
`docker-compose.yml` plus published images; if that is bolted on at the end it will be bad, and
it is the first thing a self-hoster touches.

**Households land with auth in slice 2, not later.** The `household_id` is the ownership root
(ADR-0017) — retrofitting it would touch every financial table and every query in the app.

**File import (12) comes before bank connections (16).** It works for every bank in every country
with no credentials, no third party and no regulatory status. Connections are an enhancement on
top, and some users will never be able to obtain provider credentials at all (ADR-0020).

**Mobile (15) waits for a real API.** Building a client against endpoints that do not exist is
worse than not building it. Note that the designs treat the phone as *the primary surface*, not a
companion — every screen is drawn at 390 and at desktop width. Late in the order is a sequencing
call about dependencies, not a statement that mobile matters less.

**Internationalisation is not a slice.** It is a constraint on every slice from 1 onwards
(ADR-0023): strings come from translation files, amounts and dates are never hand-formatted, and
layouts are RTL-safe. Retrofitting it after fifty screens exist is a rewrite; honouring it from
the first component is nearly free. The same applies to currency (ADR-0022) — totals are
currency-aware from the first sum, not after someone adds a second account.

**The assistant is last (17)** and is now a separate optional container that most instances will
never run (ADR-0027) — which is also why it can be last without holding anything up. It is still
last because there is nothing to analyse until transactions and budgets exist, and
because it is the feature most able to damage trust if rushed.

## The old legacy-data question

Previously tracked as a roadmap slice. It is no longer product scope: Nightjar Budget is a product for
other people, not a migration of one person's 2021 Heroku data. If the owner wants their own old
records, that is a personal one-off import, and everything needed to write it is preserved in
`domain/legacy-app.md`.

Removed from the numbered roadmap rather than left dangling.
