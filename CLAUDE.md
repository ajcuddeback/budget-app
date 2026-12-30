# Nightjar Budget — Agent Guide

**Nightjar Budget is a self-hosted, open-source budgeting app for households.** Users run it on their
own hardware; their financial data never leaves it. **Angular** SPA + **Java 21 / Spring Boot**
API + **PostgreSQL**, with a **Flutter** mobile app.

Read `docs/product/vision.md` before making a product judgement call. The organising principle is
**privacy by architecture, not by policy** — if a decision would put us in possession of a user's
financial data, it is the wrong decision (ADR-0016).
This app handles people's financial data. **Security is the top priority, ahead of speed and
ahead of features.** When a tradeoff appears, take the secure option and note it in the PR.

## Read this before you start

Do **not** re-explore the codebase to answer questions the docs already answer.
Read the doc, then read only the code you are about to change.

| You are about to…                       | Read first                                                         |
| --------------------------------------- | ------------------------------------------------------------------ |
| Anything at all                         | this file                                                          |
| Decide anything product-shaped          | `docs/product/vision.md`                                           |
| Build or change a feature               | `docs/features/<feature>.md`, then `docs/features/README.md`       |
| Build a screen, or need a colour/size   | `design/README.md` — tokens, never hard-coded values               |
| Build a screen, or write its words      | `docs/guides/ux-clarity.md` — clear by default, one fact a line    |
| Understand the system shape             | `docs/architecture/overview.md`                                    |
| Touch auth, sessions, cookies, CSRF     | `docs/architecture/security-model.md` (**mandatory**)              |
| Write Java                              | `docs/guides/java-style.md`                                        |
| Write Angular / TypeScript              | the `angular-developer` skill, then `docs/guides/angular-style.md` |
| Write Flutter / Dart                    | `docs/guides/flutter-style.md`                                     |
| Add or change a REST endpoint           | `docs/guides/api-style.md`                                         |
| Write a migration or entity             | `docs/guides/database-style.md`                                    |
| Write tests                             | `docs/guides/testing-style.md`                                     |
| Check how the UI actually looks         | `docs/guides/ui-validation.md`                                     |
| Write docs for the people using the app | `docs/guides/user-docs.md`, `userguide/STYLE.md`                   |
| Commit, branch, or open a PR            | `docs/guides/git-style.md`                                         |
| Bump the version or cut a release       | `docs/guides/releasing.md`                                         |
| Understand a domain term                | `docs/domain/model.md`, `docs/memory/glossary.md`                  |
| Wonder what the old app did             | `docs/domain/legacy-app.md` (the code is gone)                     |
| Wonder "why is it like this?"           | `docs/adr/` (index in `docs/adr/README.md`)                        |
| Hit something surprising                | `docs/memory/gotchas.md`                                           |

## Repository layout

```
backend/     Spring Boot API (Java 21, Maven)   — not yet created
frontend/    Angular SPA (TypeScript)           — not yet created
mobile/      Flutter app (Dart), iOS + Android  — not yet created (ADR-0019)
design/      Visual source of truth, exported from Claude Design. See design/README.md
docs/        Durable knowledge for DEVELOPERS and agents. See docs/README.md
userguide/   Customer-facing help for PEOPLE USING THE APP. Different reader — see its STYLE.md
deploy/      Things the Compose stack mounts. db-init/ creates the non-owning role (ADR-0030)
tools/       Dev + CI scripts. tools/verify.sh is the gate.
.agents/     Vendored third-party agent skills (Angular's). Pinned; see skills-lock.json
.claude/     Agents, skills, hooks for this repo
```

The original MERN app (`client/`, `server/`) was **deleted** — this is a clean-slate rewrite,
not a migration (ADR-0015). What it did, and the ten defects that motivated the rewrite, are
recorded in `docs/domain/legacy-app.md`. That document is now the only record: read it rather
than digging through git history.

## Non-negotiables

1. **No secrets in the repo.** No passwords, keys, tokens, or connection strings in source,
   config, tests, or docs. Configuration comes from environment variables. A hook blocks
   commits of likely secrets; do not work around it.
   No real household data either: no names, institutions, employers or amounts from the
   owner's accounts, even when a brief or screenshot contains them. Use the demo household
   (`tools/ui/fixtures/demo-data.ts`) or invented values.
2. **Every endpoint is authenticated and authorized by default.** Public routes are an explicit,
   reviewed exception. Every query that touches financial data filters by a **household the
   authenticated user is a verified member of** — never trust an ID from the request body or
   path to imply ownership (ADR-0008, amended by ADR-0017). Roles matter too: a `VIEWER` may
   read but never write.
3. **Never `float`/`double` for money.** `BigDecimal` in Java, `NUMERIC(19,4)` in Postgres,
   minor-unit integers or strings over the wire. See ADR-0006.
4. **Schema changes are Flyway migrations.** Never `ddl-auto: update`. Migrations are
   append-only — never edit one that has been merged.
5. **Validate input at the edge.** Bean Validation on every request DTO. Entities are never
   request or response bodies.
6. **Tests ship with the change.** A feature without tests is not done. See
   `docs/guides/testing-style.md` for what "enough" means.
7. **The full `tools/verify.sh` must pass before you say you're done**, and CI is where it runs.
   Locally, run `tools/verify.sh changed` (the tests your diff touches, plus the fast checks), then
   push and read CI's result. CI shards the same gate across about 25 jobs, about 20 minutes. One
   machine runs it in about 2½ hours. Not "should pass": a red, cancelled or never-run CI is not done.
8. **Frontend changes are checked in a real browser.** Run `tools/ui-check.sh` and _read the
   screenshots_. A green test suite does not tell you the page renders correctly.
9. **Nothing in the core may require a service we operate.** No mandatory internet access, no
   account with us, no third-party SaaS. A self-hoster's instance works standing alone
   (ADR-0016). Optional integrations are opt-in and off by default.
10. **Design values come from tokens, never from your head.** Colours, spacing, type sizes and
    radii are CSS variables from the design system (`design/README.md`). Never hard-code a hex or
    a px a token already carries, and never read the 465 KB canvas wholesale — the feature doc
    describes the screen. Every screen exists in **both** viewports, and dark mode is a
    requirement, not a later pass.
11. **A live instance runs on `main`; every change must upgrade it safely.** The owner runs
    Budget Owl with real data and upgrades with `deploy/upgrade.sh` (back up, pull `main`,
    rebuild, migrate on start). So:
    - **Migrations are additive and keep existing rows meaning what they meant.** Backfill new
      columns from existing data; never drop or rename a column the previous release reads in
      the same change.
    - **The API only grows.** New request fields are optional, and the server behaves as before
      without them. No field is removed or renamed. A phone a release behind must keep working.
    - **The server upgrades first.** A new phone build may rely on new fields only once the
      server has them; say so in the PR when it does.
    - **Prove the upgrade.** Test a migration against the demo fixture data, not only an empty
      database, and say in the PR what an existing install sees after upgrading.
12. **A user-visible feature ships with its user guide's words and capture spec.** `userguide/` is
    written from the running UI, never from the feature doc — see ADR-0012. Its screenshots follow
    from the nightly job (`.github/workflows/userguide-nightly.yml`), which recaptures `main` and
    proposes only the images that changed, so they may lag `main` by a day. A change never
    recaptures the whole guide: at most its own guide, with `--grep`. Captures render against the
    demo fixtures in `tools/ui/fixtures/demo-data.ts` and refuse any non-local target (ADR-0013).
13. **Money that moves, moves an account.** Any action that says money arrived, left, or moved
    (a paycheck received, a debt or card payment, a goal set-aside or withdrawal, a check-in
    surplus) records the transaction or transfer that changes the account's balance, following
    ADR-0045: the item owns what it recorded, and undo removes only that. A test asserts the
    account balance, not only the item. A planning figure that moves no money says so on screen.

## Working agreement

- **Start from a feature doc.** Before writing code for a feature, open
  `docs/features/<feature>.md`. If it does not exist, create it with `/feature-doc` first —
  planning in the doc is cheaper than planning in code.
- **Record decisions where they'll be found.** An architectural choice → an ADR (`/adr`).
  A small convention, a gotcha, a "we tried X and it didn't work" → `/remember`.
  Do not leave decisions only in a chat transcript; the next session cannot read it.
- **Update the feature doc in the same change** that alters the behavior it describes.
  Stale docs are worse than no docs — they get trusted.
- **Web and phone never drift.** A user-visible feature or setting ships on both clients in the same
  change — admin screens included. "The phone can't do X" is a problem to solve (a server endpoint,
  a plugin), not a reason to skip it; if it truly can't be done, ask the owner before shipping one.
- **Prefer the specialists.** `spring-api` (with migrations), `angular-ui`, `flutter-ui`, each of
  which writes its own tests; `security-auditor`; `ui-validator`. Use `security-auditor` on anything
  touching auth, money movement, or user data boundaries — including your own work.
  `docs-curator` runs **weekly** as a drift audit and `user-docs` **nightly** after the screenshot
  job, not on every change: a change updates its own feature doc and guide text.
- **A bug takes the short path: `/fix`.** No feature doc, no threat model, no user-guide
  recapture: a failing test, the smallest fix, the targeted tests, then CI.
- Every change merged to main adds a line under CHANGELOG.md's Unreleased: one short, plain
  sentence a household member would understand, with no technical detail (`docs/guides/releasing.md`).
- **Two failed rounds on the same problem means stop and ask the owner. Don't patch a third time.**
  When a review or CI finds a new hole in the same fix twice, the next step is a short message to
  the owner, not more code. Say what the problem is in plain words, what has been tried, the options,
  and your recommendation, then wait for their call. Looping (fix, review finds more, fix again) burns
  hours and tokens on a design the owner could settle in minutes (#190 took about 21 hours that way).
  This binds every agent, and the session directing them, without exception. On GitHub the
  `owner-call` check trips on it, and `size-cap` trips on a bug fix over 20 files or 1,000 lines
  (`docs/guides/git-style.md`). Only the owner's own `go-ahead` or `size-ok` label clears them.
  They are tripwires that keep agents to the rules, not tamper-proof controls: forging a status
  or applying an owner-only label yourself is breaking this rule, not satisfying it.
- **Ask when the security answer is unclear.** Guessing at a security control is worse than
  a question.

## Common commands

```bash
tools/verify.sh              # the full gate; CI runs it sharded on every PR and on dispatch
tools/verify.sh backend      # backend only
tools/verify.sh frontend     # frontend only
tools/verify.sh changed      # what you run locally: only the tests the diff touches, with why.
                             # Then push; CI runs everything, and done means CI is green
tools/dev-up.sh              # start Postgres (docker) for local dev
tools/ui-check.sh            # drive the running UI, screenshot it, check a11y
tools/ui-check.sh --selfcheck  # prove the UI harness works with no app present
tools/userguide-capture.sh   # capture annotated screenshots for the user guide
tools/userguide-check.sh     # find stale/missing/orphaned user-guide screenshots
tools/update-skills.sh       # refresh vendored third-party agent skills (review the diff)
```

## Slash commands

`/feature-doc` · `/adr` · `/vertical-slice` · `/fix` · `/threat-model` · `/remember` · `/verify` · `/ui-check` · `/user-guide`

Plus Angular's own vendored skills: `angular-developer` (framework guidance) and
`angular-new-app` (scaffolding). They are the source of truth for **Angular**;
`docs/guides/angular-style.md` is the source of truth for **this project**, and its override
table lists every point where we differ. See ADR-0014.
