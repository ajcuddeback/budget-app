# Feature Docs

**One document per user-facing feature.** This is the first thing to read before working on a
feature and the last thing to update after changing it.

## Why this exists

Without it, every session re-derives the same understanding by reading the same code: what the
rules are, which endpoints exist, what the edge cases were, what was deliberately left out.
That is slow, expensive, and inconsistent — two sessions reading the same code reach different
conclusions about intent, because intent isn't in the code.

A feature doc is the answer to "what is this supposed to do, and what did we already decide?"

## Rules

1. **Create it before writing code.** Use `/feature-doc`. Designing in prose is cheaper than
   designing in Java.
2. **Update it in the same change** that alters the behavior. Not in a follow-up, not later.
   A stale feature doc is worse than none, because it gets trusted.
3. **Record what you decided *not* to do**, and why. "Out of scope" saves the next session from
   re-proposing it.
4. **Keep the status line honest.** `Planned` / `In progress` / `Shipped` / `Deprecated`.
5. One file, `kebab-case.md`, named for the feature as a user would name it.

## Registry

| Feature | Status | Doc |
|---|---|---|
| Authentication & households | Shipped — API, web UI and user guide | [authentication-and-households.md](authentication-and-households.md) |
| Accounts (money containers) | Shipped — API, web UI and user guide | [accounts.md](accounts.md) |
| Categories | Shipped — API and web UI; user guide outstanding | [categories.md](categories.md) |
| Transactions | Shipped — API and web UI; user guide outstanding | [transactions.md](transactions.md) |
| Envelopes | Shipped — API, web UI and user guide | [envelopes.md](envelopes.md) |
| Bills & income | Shipped — API, web UI and user guide | [bills-and-income.md](bills-and-income.md) |
| Saving up for a bill: a bill's own fund, counted monthly (#212) | Server built behind a flag (off); clients, check-in and Reports to come (ADR-0093) | [save-up-bills.md](save-up-bills.md) |
| Transfers | In progress — slice 8 | [transfers.md](transfers.md) |
| Household management (invites, roles) | Shipped with authentication & households | [authentication-and-households.md](authentication-and-households.md) |
| File import (CSV/OFX/QIF) | Shipped — API, web UI and user guide (slice 12) | [file-import.md](file-import.md) |
| Rules: file and rename new rows (#97) | Shipped in 0.7.0 — API, web, phone and user guide | [transaction-rules.md](transaction-rules.md) |
| Rules: one place for every kind of automatic rule (#196) | Built for 0.9.2 — API, web, phone and user guide | [rules.md](rules.md) |
| Bank connections | Planned — specced (slice 16), nothing built | [bank-connections.md](bank-connections.md) |
| Admin console (instance operation) | In progress — slice 9 | [admin-console.md](admin-console.md) |
| System health: storage, backups and background jobs, read-only (Admin) | Shipped — API, web, phone, deploy script and user guide (#70, 0.7.0) | [system-health.md](system-health.md) |
| Logs: the server's own log, redacted, with levels and retention set in Admin | In progress (0.8.2) — backend built; web and phone in progress; user guide not written | [logs.md](logs.md) |
| Notifications to a self-hosted ntfy server or a webhook | Shipped — API, web, phone and user guide (#152, 0.7.0) | [notifications.md](notifications.md) |
| Debt plan & debt detail | Done — slice 10 | [debt-plan.md](debt-plan.md) |
| Goals | Done — slice 11 | [goals.md](goals.md) |
| Reporting & insights | Done — slice 13 | [reporting.md](reporting.md) |
| Weekly check-in | Done — slice 14 | [weekly-check-in.md](weekly-check-in.md) |
| Mobile app (Flutter) | Done — slice 15 (device checks pending) | [mobile-app.md](mobile-app.md) |
| Deployment: install, back up, restore, upgrade | Done — slice 15b; running live on the owner's Proxmox VM | [deployment.md](deployment.md) |
| Money flow: how plans and accounts connect | Agreed — steps 1 and 2 shipped; step 3 next | [money-flow.md](money-flow.md) |
| Home (dashboard): the month at a glance, web and phone | Agreed 2026-11-29 — first version, not built (#40) | [dashboard.md](dashboard.md) |
| Assets and net worth, with opt-in live metal prices | Shipped — API, web, phone and user guide (#36); value history (#80): server only so far | [assets.md](assets.md) |
| Net worth history: a daily line rebuilt from the data | Shipped — API, web, phone and user guide (#69, 0.6.0) | [net-worth-history.md](net-worth-history.md) |
| What's new (release notes from `CHANGELOG.md`), web and phone | Shipped — API, web, phone and user guide | [whats-new.md](whats-new.md) |
| Planner: what-if scenarios over the real plan, web and phone | Backend and web built (#54, 0.6.0): scenarios, one-month comparison, apply-back, `/planner`. Phone not built | [planner.md](planner.md) |
| Calendar feed: a private link calendar apps subscribe to (#153) | Built — API, web, phone and user guide (0.7.0) | [calendar-feed.md](calendar-feed.md) |
| Owl chat (AI insights) | Planned | _not written_ |

Keep this table current — it is the index an agent scans first.
