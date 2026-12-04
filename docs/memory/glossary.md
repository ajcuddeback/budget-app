# Glossary

What words mean **in this app**. When a term is ambiguous in general use, this file is the
tiebreaker. Add with `/remember`.

| Term | Meaning here |
|---|---|
| **Account** | A container where money sits — checking, savings, credit card, cash. *Not* a user login. When you mean the login, say **user** or **user account**. |
| **Amount** | A signed `Money` value. Negative is an outflow. Never an unsigned number plus a separate direction flag. |
| **Balance** | Derived: opening balance plus the sum of an account's transactions. Never a stored mutable column. |
| **Bill** | A named obligation that recurs — rent, a subscription. First-class since ADR-0025. Its per-period instance is a **BillOccurrence**, which carries the due date, the expected amount, a status, and what was actually paid. |
| **BillOccurrence** | One instance of a bill in one period. Planned and actual are both kept. Not a `Transaction` — it contributes to the plan, never to the ledger (ADR-0025). |
| **ChargeRule** | The mapping from a bill to the `(payee, account)` whose charge pays it. Created only by completing a weekly check-in, removed with **Unmap** on Bills & income. It only pre-answers a later check-in; nothing matches at import (ADR-0041). Entirely optional. |
| **PayeeRule** | "Always file {payee} here": one category per payee, created only by completing a weekly check-in. It only pre-answers a later check-in, marked *your rule*; import never sets a category (ADR-0041). Listed and removable on the categories page. |
| **Surplus** (check-in) | Last week's target minus the week's unbudgeted spending. When positive, it goes to one place: a debt, a goal, or next week. A debt payment or goal contribution it makes has provenance `CHECK_IN` and moves no money. |
| **Category** | A classification for spending or income. Two levels maximum. |
| **Cleared** | A transaction the bank has actually processed, as opposed to `PENDING`. |
| **Envelope** | An amount you decided on and spend down — groceries, fuel, adhoc. First-class, and the primary planning tool for variable spending. Entries are logged by hand; remaining is computed live. Not a `Bill`: a bill is owed on a date, an envelope is chosen. |
| **Household** | The ownership root for all financial data (ADR-0017). **Exactly one per instance** (ADR-0026) — a solo user is a household of one, and its `OWNER` is the person running the server. Not a synonym for "user" or "account". |
| **HouseholdMember** | A user's membership of a household, carrying a role: `OWNER`, `MEMBER` or `VIEWER` |
| **Scenario** | A household's named what-if on the Planner (ADR-0061). It follows the real plan and stores only its **changes**, so an unedited scenario equals the real plan. Shared with the household: every member reads it, a `VIEWER` never writes it. Nothing in it reaches What's left, the check-in, Home, reports or imports. |
| **Change** (scenario) | One edit a scenario holds: add an item, edit some of its fields, or remove it, for a bill, an income source, one month's envelope, or the debt plan's extra. At most one per item. It can go **stale** (`TARGET_CHANGED`, `TARGET_GONE`, `UNREADABLE`) without failing a read, and one at a time can be **applied** to the real plan through the real write method, which consumes it. |
| **Aggregator** | A third party providing bank feeds (SimpleFIN, GoCardless, Plaid). The **user** holds the credentials, not us (ADR-0020) |
| **Self-hoster** | Our primary user: someone running Budget Owl on their own hardware. Assume no service of ours is reachable |
| **Base currency** | The household's currency for roll-ups. Not what any transaction is stored in |
| **Display currency** | A per-member preference for what they see. Changes presentation only, never stored data (ADR-0022) |
| **Converted** | A figure derived from a rate on a date. Always labelled as such, never persisted, never the input to stored arithmetic |
| **Locale** | A per-member language and formatting choice. Independent of currency — English text with German number formatting is legitimate |
| **Contribution** | Money a household records as set aside for a goal (slice 11, planned; `docs/features/goals.md`). A dated, signed plan record, not a transaction: it writes no ledger row and moves no balance (ADR-0035's reasoning). A negative one is a **withdrawal**. It may link to the real transaction as evidence. Not the **monthly contribution**, which is the goal's planned amount per month, set as effective-dated steps. A goal's saved figure is its starting amount plus its contributions. |
| **Kept** | A reporting figure (slice 13, shipped; `docs/features/reporting.md`): the sum of every non-transfer transaction in one currency and one month, so `income − spending + uncategorisedIn − uncategorisedOut`. Signed; negative means more went out than came in. It looks back at the ledger, and the server checks the identity on every month it reports. Not **Left over**, which is a plan figure for the current month. On screen, Insights says "Kept an average of …" and "Avg kept …/mo". |
| **Income** | A transaction with a positive amount in a category of kind `INCOME`. Distinct from an **IncomeSource**, which is the *scheduled* arrival — salary every other Wednesday — and carries whether its figure is derived from history or entered by hand. |
| **Left over** | What remains after income, bills, envelopes, **the debt minimums that are not already a bill row, and what the month's goals set aside** are accounted for: `left = income − bills − envelopesAllocated − debtMinimumsNotInBills − debtPlanExtra − goalsSetAside`. The fourth term arrived with slice 10 and changed a figure slice 7 had already shipped (`docs/features/debt-plan.md`, decision 2); a minimum that is also a bill is counted once, and `owed` — a balance, not a monthly commitment — is never subtracted. The fifth arrived with slice 11 (`docs/features/goals.md`, decision 2): each unarchived, base-currency goal counts the greater of its plan and what was recorded for the month, a goal's starting amount is in no month, and the debt plan's extra, the sixth term, is committed money that comes off it too (ADR-0052). A product term the designs use on Bills & Income — in code and in the API, prefer **net** or **available**. |
| **Money** | The value object: `BigDecimal` + currency. Never a bare number. |
| **Payee** | Who money went to or came from. Normalized so "STARBUCKS #1234" and "Starbucks" are one payee. |
| **Period** | A `YearMonth`. Serialized `"2026-08"`. Replaces the legacy month/year string pair. |
| **Reconciled** | A transaction confirmed against a bank statement. Stronger than `CLEARED`. |
| **Debt** | A balance being reduced, with terms. Where the month's bills figure already carries that minimum (`debts.bill_id` names a bill with an unskipped occurrence in the period), it is the bill's row and is counted once; where it does not — no link, or a link to a bill that is retired, not due this month, or skipped — the minimum is what Bills & Income subtracts. The balance is an **anchor** plus the payments after it, never a stored total. |
| **Balance source** | Where a debt's balance came from: a linked statement, a figure the user confirmed, or Owl's estimate. Never presented identically — an inferred number and a confirmed one are different claims. |
| **Check-in** | The weekly four-step pass: what's new, categorize, bills, next week. Steps with nothing to answer are skipped. Persisted as a draft on the server (answers saved as given, nowhere in the browser); nothing takes effect until it is finished, and a finished one is read-only. Next week's figure is built from **Left over** (ADR-0040). |
| **Owl** | The optional assistant. Runs in a self-hosted sidecar or does not exist on that instance (ADR-0027). |
| **Operator** | The person running the instance. Same person as the household `OWNER` (ADR-0026) — not a separate role. |
| **Safe to spend** | Not a separate figure. The product's one "you can spend" number is **What's left**: the month's `left` from `GET /api/periods/{M}/summary` (expected income minus bills, envelope allocations, debt minimums not in a bill, the debt plan's extra, and goal set-asides). Home leads with it and the check-in's weekly figure is derived from it (ADR-0040). A balance-based figure is deliberately not built. Derived, never stored. |
| **Transfer** | Money moved between two of the user's own accounts. A linked pair of transactions sharing a `transferGroupId`. Never income or expense in reporting. |
| **User** | A person with credentials. **Not** the ownership root — a user reaches financial data only through household membership (ADR-0017). Say **user** or **user account** for the login; say **Account** only for a place money sits. |
