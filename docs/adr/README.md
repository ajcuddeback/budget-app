# Architecture Decision Records

An ADR captures **one decision, its context, and its consequences** at the moment it was made.

## Rules

- **Immutable.** Never rewrite the substance of an accepted ADR. If the decision changes, write
  a new one that supersedes it and add a `Superseded by ADR-NNNN` line to the old one. The
  record of what we believed and why is the point.
- **Numbered sequentially**, zero-padded: `0012-short-kebab-title.md`.
- **Write it when the decision is made**, not at the end of the project.
- Use `/adr` to create one — it picks the next number and fills the template.

## When something deserves an ADR

- It is hard or expensive to reverse.
- Someone will ask "why on earth is it like this?" in six months.
- We rejected a reasonable alternative, and the reason matters.
- It changes a security posture, a data model, or a public contract.

Not everything is an ADR. A naming convention goes in `memory/conventions.md`; a surprise goes
in `memory/gotchas.md`. Reach for an ADR when the _reasoning_ is what needs preserving.

## Index

| #                                                                | Title                                                           | Status                     | Date       |
| ---------------------------------------------------------------- | --------------------------------------------------------------- | -------------------------- | ---------- |
| [0001](0001-record-architecture-decisions.md)                    | Record architecture decisions                                   | Accepted                   | 2026-08-27 |
| [0002](0002-rewrite-to-angular-and-spring.md)                    | Rewrite to Angular + Spring Boot                                | Accepted                   | 2026-08-27 |
| [0003](0003-postgresql-as-datastore.md)                          | PostgreSQL as the datastore                                     | Accepted                   | 2026-08-27 |
| [0004](0004-session-cookie-authentication.md)                    | Session-cookie authentication, not JWT                          | ~~Superseded by 0018~~     | 2026-08-27 |
| [0005](0005-monorepo-layout.md)                                  | Monorepo: `backend/` + `frontend/`                              | Accepted                   | 2026-08-27 |
| [0006](0006-money-representation.md)                             | Money as BigDecimal / NUMERIC(19,4)                             | Accepted                   | 2026-08-27 |
| [0007](0007-flyway-migrations.md)                                | Flyway migrations, never ddl-auto                               | Accepted                   | 2026-08-27 |
| [0008](0008-user-scoped-data-access.md)                          | Every query scoped to the authenticated user                    | Accepted (amended by 0017) | 2026-08-27 |
| [0009](0009-testcontainers-over-h2.md)                           | Testcontainers over H2                                          | Accepted (amended by 0084) | 2026-08-27 |
| [0010](0010-ai-harness-and-doc-structure.md)                     | AI harness and documentation structure                          | Accepted                   | 2026-08-27 |
| [0011](0011-playwright-ui-validation-harness.md)                 | Playwright harness for agent-driven UI validation               | Accepted                   | 2026-08-28 |
| [0012](0012-customer-facing-user-guide.md)                       | Customer-facing user guide captured from the running app        | Accepted (amended by 0013) | 2026-08-28 |
| [0013](0013-captures-render-against-fixtures.md)                 | Captures render against fixtures, never a live app              | Accepted                   | 2026-08-28 |
| [0014](0014-adopt-official-angular-skills.md)                    | Adopt the official Angular agent skills                         | Accepted                   | 2026-08-28 |
| [0015](0015-delete-the-legacy-app.md)                            | Delete the legacy app; rebuild from scratch                     | Accepted                   | 2026-08-29 |
| [0016](0016-self-hosted-open-source-product.md)                  | Budget Owl is a self-hosted, open-source product                | Accepted (amended by 0027) | 2026-09-05 |
| [0017](0017-households-own-financial-data.md)                    | Households, not users, own financial data                       | Accepted (amended by 0026) | 2026-09-05 |
| [0018](0018-first-party-auth-with-optional-oidc.md)              | First-party auth, optional OIDC, opaque tokens for mobile       | Accepted                   | 2026-09-05 |
| [0019](0019-flutter-for-mobile.md)                               | Flutter for the mobile app                                      | Accepted                   | 2026-09-05 |
| [0020](0020-bank-connections-use-user-credentials.md)            | Bank connections use the user's own credentials                 | Accepted                   | 2026-09-05 |
| [0021](0021-licence-agpl-3.md)                                   | Licence — AGPL-3.0                                              | Accepted                   | 2026-09-25 |
| [0022](0022-multi-currency-display.md)                           | Multi-currency — store in account currency, convert for display | Accepted (amended by 0039) | 2026-09-07 |
| [0023](0023-internationalisation.md)                             | Internationalisation — runtime locale, codes over prose         | Accepted                   | 2026-09-07 |
| [0024](0024-test-quality-enforcement.md)                         | Measure test quality, not just coverage                         | Accepted                   | 2026-09-07 |
| [0025](0025-bills-are-occurrences-not-generated-transactions.md) | Bills are occurrences with a status, not generated transactions | Accepted                   | 2026-09-09 |
| [0026](0026-one-household-per-instance.md)                       | One household per instance; the owner is the operator           | Accepted                   | 2026-09-25 |
| [0027](0027-llm-is-an-optional-self-hosted-sidecar.md)           | The assistant is an optional self-hosted sidecar, or absent     | Accepted                   | 2026-09-25 |
| [0028](0028-account-last-four-digits.md)                         | Store an optional last four digits on an account                | Accepted                   | 2026-10-10 |
| [0029](0029-one-instance-administrator.md)                       | Exactly one instance administrator, enforced in the schema      | Accepted                   | 2026-11-14 |
| [0030](0030-the-runtime-cannot-change-the-schema.md)             | The runtime connects as a role that cannot change the schema    | Accepted                   | 2026-11-16 |
| [0031](0031-envelope-periods-and-rollover.md)                    | An envelope's period is a label; rollover is not built yet      | Accepted                   | 2026-11-20 |
| [0032](0032-bill-occurrences-are-projected-not-generated.md)     | Bill occurrences are projected on read, not generated           | Accepted                   | 2026-11-20 |
| [0033](0033-a-transfer-is-a-linked-pair-and-may-cross-currencies.md) | A transfer is a linked pair; a cross-currency pair does not sum to zero | Accepted      | 2026-11-21 |
| [0034](0034-rotating-the-oidc-client-secret-withdraws-the-proof.md) | Rotating the OIDC client secret withdraws the proof that the provider works | Accepted      | 2026-11-22 |
| [0035](0035-a-debt-payment-is-a-plan-record-not-a-transaction.md) | A debt payment is a plan record, not a transaction | Accepted      | 2026-11-23 |
| [0036](0036-the-ladder-never-overpays-a-rung.md) | The ladder never overpays a rung; the leftover flows down the same month | Accepted      | 2026-11-24 |
| [0037](0037-import-preview-is-stateless-commit-re-uploads-the-file.md) | An import preview is stateless; the commit re-uploads the file and proves it with a digest | Accepted      | 2026-11-25 |
| [0038](0038-an-imported-file-is-never-stored.md) | An imported file is never stored — not its bytes, not its name, not its hash | Accepted      | 2026-11-25 |
| [0039](0039-reports-are-per-currency-until-rates-exist.md) | Reports are per currency; exchange rates and the roll-up get their own slice | Accepted      | 2026-11-25 |
| [0040](0040-next-weeks-figure-is-built-from-the-plan.md) | Next week's spending figure is built from the plan, not from balances | Accepted      | 2026-11-26 |
| [0041](0041-payee-and-charge-rules-act-only-through-a-completed-check-in.md) | Payee and charge rules act only through a completed check-in | Accepted (amended #112) | 2026-11-26 |
| [0042](0042-the-mobile-app-reaches-a-server-over-verified-https-and-keeps-an-encrypted-cache.md) | The mobile app reaches a server only over verified HTTPS, and keeps an encrypted, read-only cache | Accepted      | 2026-11-26 |
| [0043](0043-interest-is-charged-once-per-debt-per-month.md) | Interest is charged once per debt per calendar month | Accepted      | 2026-11-27 |
| [0044](0044-income-projects-paychecks-and-its-terms-are-effective-dated.md) | Income projects paychecks, and its pay terms are effective-dated | Accepted      | 2026-11-28 |
| [0045](0045-every-real-movement-is-a-transaction-and-plan-items-link-to-it.md) | Every real movement is a transaction, and plan items link to what fulfilled it | Accepted      | 2026-11-28 |
| [0046](0046-freed-minimums-roll-down-and-the-plan-field-is-the-extra.md) | Freed minimums roll down; the plan's field is the extra | Accepted      | 2026-11-29 |
| [0047](0047-a-linked-bill-pays-its-debt-on-its-cadence-less-its-confirmed-parts.md) | A linked bill pays its debt on its cadence, less its confirmed parts | Accepted      | 2026-11-29 |
| [0048](0048-apks-are-signed-with-an-owner-held-key-and-built-by-ci-on-published-releases.md) | APKs are signed with an owner-held release key and built by CI on published Releases | Accepted (amended by 0054, 0091) | 2026-11-30 |
| [0049](0049-whats-left-is-income-less-one-committed-figure.md) | What's left is income less one committed figure, with debts shown as debts | Accepted      | 2026-11-29 |
| [0050](0050-live-metal-prices-are-an-opt-in-server-side-call-carrying-only-a-symbol.md) | Live metal prices are an opt-in, server-side call that carries only a symbol | Accepted      | 2026-11-30 |
| [0051](0051-a-repeating-envelope-is-a-series-that-copies-itself-into-each-month.md) | A repeating envelope is a series that copies itself into each month | Accepted      | 2026-11-30 |
| [0052](0052-the-debt-plans-extra-is-committed-and-comes-off-whats-left.md) | The debt plan's extra is committed money and comes off What's left | Accepted      | 2026-11-30 |
| [0053](0053-today-is-read-in-the-instances-time-zone.md) | Today is read in the instance's time zone | Accepted      | 2026-12-01 |
| [0054](0054-releases-are-tagged-by-ci-when-the-owner-merges-a-version-bump.md) | Releases are tagged by CI when the owner merges a version bump | Accepted      | 2026-12-01 |
| [0055](0055-net-worth-history-is-rebuilt-from-the-data-and-stored-only-as-a-cache.md) | Net worth history is rebuilt from the data and stored only as a cache | Accepted      | 2026-12-02 |
| [0056](0056-bill-amounts-and-debt-terms-are-effective-dated.md) | Bill amounts and debt terms are effective-dated | Accepted      | 2026-12-02 |
| [0057](0057-planned-extra-payments-are-month-rows-the-projection-reads.md) | Planned extra payments are month rows the projection reads | Accepted      | 2026-12-03 |
| [0058](0058-a-card-payment-stays-a-transfer-and-tells-the-plan-and-the-bill.md) | A card payment stays a transfer and tells the plan and the bill | Accepted      | 2026-12-03 |
| [0059](0059-an-import-acts-on-a-recorded-row-only-on-a-per-row-answer.md) | An import acts on a recorded row only on a per-row answer | Accepted      | 2026-12-04 |
| [0061](0061-a-planner-scenario-is-an-overlay-of-changes-not-a-copy.md) | A planner scenario is an overlay of changes, not a copy | Accepted      | 2026-12-04 |
| [0062](0062-a-sale-is-a-sold-entry-or-the-assets-state-and-history-is-valued-by-the-day.md) | A sale is a Sold entry or the asset's state, and net worth values a metal by the quantity held that day | Accepted      | 2026-12-05 |
| [0063](0063-retry-safe-money-writes-with-idempotency-key.md) | Retry-safe money writes with Idempotency-Key | Accepted      | 2026-12-05 |
| [0064](0064-whats-left-counts-what-was-spent-past-the-plan.md) | What's left counts what was spent past the plan | Accepted      | 2026-12-07 |
| [0065](0065-a-balance-correction-is-a-marked-ledger-row.md) | A balance correction is a marked ledger row | Accepted      | 2026-12-18 |
| [0066](0066-bank-connections-simplefin-first-credentials-sealed-with-an-instance-key.md) | Bank connections: SimpleFIN first, credentials sealed with an instance key | Accepted | 2026-12-23 |
| [0070](0070-system-health-is-a-read-only-admin-page-fed-by-fixed-queries-and-a-host-written-record.md) | System health is a read-only admin page, fed by fixed queries and a host-written record | Accepted      | 2026-12-23 |
| [0071](0071-investments-are-valued-from-holdings-or-the-bank-and-prices-are-an-opt-in-keyed-feed.md) | Investments are valued from their holdings or the bank, and prices are an opt-in keyed feed | Accepted | 2026-12-23 |
| [0072](0072-a-home-follows-a-public-house-price-index-from-its-newest-typed-value.md) | A home follows a public house price index from its newest typed value, and the estimates are value entries | Accepted | 2026-12-24 |
| [0073](0073-a-vehicles-value-is-estimated-locally-and-a-vin-is-decoded-only-on-a-tap.md) | A vehicle's value is estimated locally, and a VIN is decoded only on a tap | Accepted | 2026-12-24 |
| [0074](0074-notifications-go-to-a-member-chosen-ntfy-or-webhook-sealed-and-address-checked.md) | Notifications go to a member-chosen ntfy topic or webhook, sealed, address-checked at every send, and claimed before they are sent | Accepted | 2026-12-24 |
| [0075](0075-a-calendar-feed-is-a-public-route-behind-a-hashed-per-member-token.md) | A calendar feed is a public, read-only route behind a hashed per-member token, off by default | Accepted | 2026-12-24 |
| [0076](0076-rules-label-new-imported-and-synced-rows.md) | Rules label new imported and synced rows, and touch past rows only when asked | Accepted | 2026-12-24 |
| [0077](0077-the-server-keeps-the-connections-key-in-its-own-key-file.md) | The server keeps the connections key in its own key file, and bank connections have an Admin switch | Accepted | 2026-12-25 |
| [0078](0078-a-bank-loan-is-tracked-as-a-debt-valued-and-never-ledgered.md) | A bank loan is tracked as a debt, valued and never ledgered | Accepted | 2026-12-25 |
| [0079](0079-money-moved-to-or-from-an-investment-is-a-filed-ledger-row.md) | Money moved to or from an investment is a filed ledger row, and the value follows it only where the bank does not value it | Accepted | 2026-12-25 |
| [0080](0080-card-reminders-are-local-notifications-the-phone-books-itself.md) | Card reminders are local notifications the phone books itself | Accepted | 2026-12-24 |
| [0081](0081-a-future-month-leaves-out-the-debts-the-plan-has-cleared.md) | A future month leaves out the debts the payoff plan has cleared by then | Accepted | 2026-12-24 |
| [0082](0082-synced-transfers-and-card-payments-pair-themselves-when-unambiguous.md) | Synced transfers and card payments pair themselves when the match is unambiguous, and ask otherwise | Accepted | 2026-12-25 |
| [0083](0083-a-bill-is-matched-by-its-statement-name-the-amount-only-decides-auto-vs-flag.md) | A bill is matched by its statement name; the amount only decides auto or ask | Accepted | 2026-12-25 |
| [0084](0084-ci-shards-the-slow-suites-and-the-required-check-proves-they-add-up.md) | CI shards the slow suites, and the required check proves the shards add up | Accepted | 2026-12-26 |
| [0085](0085-home-answers-needs-you-in-place-and-the-warm-redesign-replaces-the-organic-look.md) | Home answers *Needs you* in place, and the warm redesign replaces the Organic look and the More menu | Accepted | 2026-12-26 |
| [0086](0086-money-that-moves-everything-follows.md) | Money that moves, everything follows: every consumer stated and tested, ownership followed both ways | Accepted | 2026-12-26 |
| [0087](0087-pending-bank-rows-are-shown-outside-the-ledger-and-never-counted.md) | Pending bank rows are shown outside the ledger and never counted | Accepted | 2026-12-27 |
| [0090](0090-logs-are-stored-in-the-instances-own-database-redacted-at-write-time.md) | Logs are stored in the instance's own database, redacted at write time | Accepted | 2026-12-27 |
| [0091](0091-rename-to-nightjar-budget-with-a-new-phone-app-id.md) | Rename to Nightjar Budget, with a new phone app id; the server, its data and its names stay | Accepted | 2026-12-29 |
| [0092](0092-a-hand-kept-card-debt-follows-its-card-by-archiving-and-a-new-card-backed-debt.md) | A hand-kept card debt follows its card by archiving it and creating a card-backed debt | Accepted | 2026-12-30 |
| [0093](0093-a-bill-can-save-up-for-itself-through-a-fund-on-the-goal-engine.md) | A bill can save up for itself through a fund on the goal engine, and its due month counts only the share | Accepted | 2026-12-31 |
