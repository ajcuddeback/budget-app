# Nightjar Budget

**A self-hosted budgeting app for your household.** It runs on your hardware. Your financial data
never leaves it — not to us, not to anyone.

A web app, an Android app, and the API behind them. All of it yours.

> **Status: in use.** Nightjar Budget runs real households' budgets today, upgraded release by release
> with `deploy/upgrade.sh`. See [`CHANGELOG.md`](CHANGELOG.md) for what each release brought and
> [`docs/roadmap.md`](docs/roadmap.md) for what is next.

## Why

Self-hosted budgeting already exists — [Actual Budget](https://actualbudget.org) and
[Firefly III](https://firefly-iii.org) are both good. Neither has a mobile app worth using, and
that is where budgeting actually happens: standing in a shop, deciding whether to buy the thing.

Nightjar Budget takes mobile seriously, and takes privacy seriously in the only way that survives
contact with reality: **privacy by architecture, not by policy.** A promise not to look at your
data is worth whatever the next funding round says it is. An architecture where the data is on
your machine and we have no path to it is worth the same regardless of what we intend.

## What it does

Everything below works on the web and on the phone.

**Envelopes** — set an amount for groceries, log against it as you spend, see what is left. Repeat
an envelope every month, and put a transaction in one from the ledger.

**Budget** — bills and income, everything scheduled in and out. Mark them paid as the month goes
on, and see what is left once they are.

**Debt plan** — every balance, its terms, and one order of attack: avalanche or snowball, with
what each costs you and when you are clear. Plan one-off extra payments, and watch your real
progress against the curve.

**Weekly check-in** — a few questions on a Sunday: anything unusual, what needs a category, which
bills cleared, where the surplus goes.

**Net worth** — accounts and assets (homes, vehicles, metals), with a history and a chart.

**Planner** — a what-if playground seeded from your real bills and income.

**Also** — paying credit cards (one or several at once), accounts grouped by type, transactions with pending and cleared, categories with payee
rules, transfers, goals, reports, file import (CSV, OFX, QIF), household sharing with roles, and
an admin console for whoever runs the server.

**Several currencies in one household.** Accounts keep their own currency, and totals are shown
per currency.

## What it will not do

**Require anything of ours.** No account with us, no mandatory internet, no third-party service in
the core. Your instance works standing alone ([ADR-0016](docs/adr/0016-self-hosted-open-source-product.md)).

**Send your finances anywhere.** A future assistant would run in a container on your own hardware
or not at all: no bring-your-own-key, no endpoint of ours
([ADR-0027](docs/adr/0027-llm-is-an-optional-self-hosted-sidecar.md)).

**Hold your bank credentials.** Bank connections are planned as optional, using _your own_
aggregator credentials, with the risk stated plainly
([ADR-0020](docs/adr/0020-bank-connections-use-user-credentials.md)). Everything works without
them; file import covers every bank today.

## Run it

- **[Installing Nightjar Budget](userguide/installing.md)** — Docker Compose on any Linux machine.
- **[Run it on Proxmox](userguide/run-it-on-proxmox.md)** — one script makes a locked-down VM that
  builds, starts and backs itself up.
- **[Give your server an HTTPS address](userguide/give-your-server-an-https-address.md)** —
  Tailscale, a reverse proxy, or your own certificate authority.
- **The Android app** — each [GitHub Release](https://github.com/ajcuddeback/budget-app/releases)
  carries a signed APK; [Obtainium](https://obtainium.imranr.dev) keeps it up to date. Check an APK
  against the certificate in the
  [signing guide](docs/guides/android-release-signing.md#release-certificate).
- **iPhone** — the code is there (Flutter), but no iOS build is published yet.

Nightly backups are signed, rotated, and restorable with one command; upgrades back up first.
The [user guide](userguide/README.md) covers the rest.

## Stack

|            |                                               |
| ---------- | --------------------------------------------- |
| API        | Java 21 · Spring Boot · PostgreSQL            |
| Web        | Angular                                       |
| Mobile     | Flutter (Android released; iOS not yet built) |
| Deployment | Docker Compose on your hardware               |

## Layout

```
backend/   Spring Boot API
frontend/  Angular SPA
mobile/    Flutter app
design/    Visual source of truth, exported from Claude Design
docs/      Architecture, decisions, specs, conventions
userguide/ Help for people using and running Nightjar Budget, written from the running UI
deploy/    Install, upgrade, backup and restore scripts; the Proxmox VM script
tools/     verify.sh (the gate), ui-check.sh, userguide-capture.sh
.claude/   AI harness: agents, skills, hooks
.agents/   Vendored Angular skills, pinned
```

## Development

```bash
tools/dev-up.sh     # local PostgreSQL in Docker
tools/verify.sh     # the gate: build, lint, test, scan — backend, frontend, mobile, docs
```

Requires Java 21, Maven 3.9+, Node 22+, Docker, and Flutter for `mobile/`.

Releases: an agent or contributor prepares the version bump as a pull request; when the owner
merges it, CI tags it, publishes the Release and builds the signed APK after the owner approves it
([releasing](docs/guides/releasing.md), [ADR-0054](docs/adr/0054-releases-are-tagged-by-ci-when-the-owner-merges-a-version-bump.md)).

## Documentation

Start at [`docs/README.md`](docs/README.md).

- [**Product vision**](docs/product/vision.md) — what this is and who it is for
- [Architecture overview](docs/architecture/overview.md)
- [Security model](docs/architecture/security-model.md) — read before touching auth
- [Decision records](docs/adr/README.md) — why things are the way they are
- [Roadmap](docs/roadmap.md)

## Contributing

Read [**CONTRIBUTING.md**](CONTRIBUTING.md) first — the standards, the mandatory tests, and how to
open a change.

**You do not have to use AI to contribute.** By hand, with a different tool, with no tool at all —
it does not matter, and a hand-written patch is not second-class here. What matters is that the
result meets the same standards, because they are not "AI rules", they are the project's
engineering standards. `docs/` holds them; `.claude/` is one way of having them applied
automatically, and you are free to ignore it.

Found a security problem? **Do not open a public issue** — see [SECURITY.md](SECURITY.md).

## Working on this with AI

If you do want the harness: [`CLAUDE.md`](CLAUDE.md) routes to the right doc so an agent starts
oriented instead of exploring, `.claude/agents/` holds the specialists, `.claude/skills/` holds the
workflows, and the gates (`verify.sh`, `ui-check.sh`, `userguide-capture.sh`) check every change.

## Licence

[**GNU AGPL-3.0**](LICENSE) — free to use, run, modify and share. If you modify Nightjar Budget and run
it as a network service, you publish your changes ([ADR-0021](docs/adr/0021-licence-agpl-3.md)).

Running it for yourself, your household, or anyone you like costs nothing and always will.
