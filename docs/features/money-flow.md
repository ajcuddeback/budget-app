# Feature: Money flow

- **Status:** Proposed — for the owner's review before #23, #24, #30 and #31 are built
- **Owner:** Repository owner
- **Last updated:** 2026-11-28
- **Related:** ADR-0033 (transfers), ADR-0035, ADR-0043, ADR-0044, `transactions.md`,
  `envelopes.md`, `bills-and-income.md`, `goals.md`, `debt-plan.md`, `file-import.md`

## Purpose

Budget Owl keeps two kinds of record: **what you planned** (bills, paychecks, envelopes, goals,
debts) and **what happened to your money** (transactions in accounts). Today they are separate, so
one real payment can take two or three steps and account balances drift from the plan. This doc
says how every way money moves is recorded, so one action records it once, in the right place,
and every plan item can show what fulfilled it.

## The rule

1. **Every real movement of money is a transaction in the account it touched.** Money between
   two of your accounts is a transfer: two linked transactions (ADR-0033).
2. **A plan item can point at the transaction that fulfilled it.** A bill occurrence, a paycheck,
   an envelope entry, a goal contribution and a debt payment each carry an optional link.
3. **One step, from either side.** Recording the plan item can record its transaction ("Paid
   from SoFi Checking"), and recording a transaction can fill a plan item ("Put in envelope").
4. **Nothing files itself.** A person chooses every link. The app may suggest; it never decides
   (envelopes.md).
5. **"Not from an account" stays valid everywhere.** Cash, gifts, and households that don't track
   accounts keep today's behaviour: the plan item is recorded with no transaction.

## What each action records

| You do                                                | Recorded                                                                                                          | Account effect                               |
| ----------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------- | -------------------------------------------- |
| Log spending in an envelope, **Paid with** an account | envelope entry + spending transaction (category from the envelope), linked                                        | that account down; a card goes more negative |
| Record a transaction, **Envelope** chosen             | transaction + envelope entry, linked                                                                              | as the transaction                           |
| **Put in envelope** on an existing transaction        | envelope entry linked to it                                                                                       | none (already recorded)                      |
| **Mark paid** on a bill, **Paid from** an account     | occurrence paid + spending transaction, linked                                                                    | that account down                            |
| **Received** on a paycheck, **Into** its account      | paycheck receipt + income transaction, linked; or link the deposit already there                                  | that account up                              |
| **Pay from** on card items, or "pay the statement"    | one transfer from the chosen account into the card; the items are marked paid by it                               | checking down, card up                       |
| Log a **debt payment**, **Paid from** an account      | debt payment + transfer into the debt's linked account, or a spending transaction if the debt has none            | as recorded                                  |
| **Set money aside** for a goal, **From** an account   | contribution + transfer to the goal's "kept in" account when that differs; an earmark when it is the same account | as the transfer                              |
| A transfer marked **Counts toward a goal**            | transfer + contribution linked to its destination leg                                                             | as the transfer                              |
| **Log interest** / the **annual fee** on a card       | spending transaction on the card, category "Interest & fees"                                                      | card down                                    |
| **Import a statement**                                | transactions; each one that matches something already recorded is merged, not added (below)                       | as imported                                  |

The **Paid with / Paid from / From / Into** field remembers the last account used per kind of
action, so the common case stays one tap. Leaving it empty records the plan item alone.

## Card items

- A spending transaction on a `CREDIT_CARD` account is a **card item**. It is **unpaid** until a
  payment into the card covers it.
- **Pay from** on selected items records one transfer for their total and marks exactly those
  items paid by it. **Pay the statement** (or any amount) settles unpaid items oldest first; a
  remainder that covers part of an item leaves it unpaid with what is still owed.
- An unpaid item shows its **age** ("unpaid 6 days"). After **more than 5 days** the phone shows
  **one** local notification for it (#23); none once paid.
- Undo: removing a payment returns its items to unpaid. A paid item can't be deleted until its
  payment is undone, so a payment never covers nothing.
- A card has an optional **credit limit**, **statement day**, **due day** and **APR** (#31). Its page
  shows balance ÷ limit.

## Cards and the debt plan

A card joins the debt plan **only** when you press **Add to debt plan** on it. A debt linked to a
card account takes its **balance from the card's ledger** — the account is the record of what is
owed — and treats payments into the card as its payments. Interest is what you log on the card.
The plan's projections (ADR-0043's once-a-month interest) work from that balance as they do for
any debt. A card not in the plan is never counted as debt.

## Planned and unplanned spending

- A spending transaction is **planned** when it is linked to an envelope entry, a bill occurrence,
  a debt payment or a goal contribution. Transfers and income are neither.
- Everything else is **unplanned**, and listed so each one can be put in an envelope or left.
- For a month, the page shows:
  - **What's left** — expected income (paychecks received + the plan's low end for the rest,
    ADR-0044) minus bills, envelopes, goals and the debt plan's monthly amount. Unchanged rule.
  - **Unplanned so far.**
  - **Room for unplanned** — what's left minus unplanned so far, never below zero.
  - **Over by** — when unplanned passes what's left: how much, and where it would come from, named
    by account: savings balances, then card headroom (limit − balance), then "stays on the card".
- Tips (#31) are worked out from these same figures and always show their arithmetic.

## Imports and double counting

Something recorded by hand ("Paid from SoFi", a card payment, a goal transfer) will also arrive in
the next statement import. The import preview **matches** each incoming row against existing
transactions in the same account: same amount, date within 3 days, not already matched. A match is
shown as "already recorded" and merged by default — the imported details (bank date, payee text)
fill in, the links stay. The person can unmatch any row. Nothing is merged silently.

## What each screen says about the others

- Every main page opens with one line saying what it is for and how it connects ("Bills are what
  you plan to pay. Mark one paid from an account to record the payment.").
- An account links to its transactions; a card shows unpaid items, limit and due day.
- A transaction row shows chips for what it fulfils (envelope, bill, goal, debt, paycheck) and, on
  a card, Paid · account · date.
- A bill occurrence, paycheck, envelope entry, contribution and debt payment show "Paid from SoFi
  Checking" (or "Not from an account") and open the linked transaction.

## Upgrade

- No existing record changes meaning, and nothing is linked by guessing. Existing `SYNCED`
  envelope entries are already links.
- New fields are optional; an older phone keeps recording plan items as today. The server
  upgrades first (CLAUDE.md #11).
- **Unplanned** counts from the month this ships, so an install with history isn't shown a year of
  "unplanned" spending on day one. A one-time "review last month" is offered instead.

## Build order

1. Links and the **Paid with / Paid from** field on envelopes, bills and transactions; **Put in
   envelope**; the screen chips. (#23 part, #30 part)
2. Card items, **Pay from**, interest, annual fee, limit/statement/due/APR, unpaid ages,
   **Add to debt plan**. (#23, #31 part)
3. Goals **From** an account and transfers **Counts toward a goal**. (#24)
4. Import matching.
5. Unplanned spending and room/over figures. (#30)
6. Card reminders (local notifications) and tips. (#23, #31)

Each step ships on its own, with its own migration, tests, user-guide pages and upgrade proof.

## Open questions for the owner

1. **Import matching window** — same amount within **3 days**? Card transactions often post 1–2
   days later; some banks take longer.
2. **Pay the statement** — settle oldest items first (proposed), or always make you pick?
3. **Over by** — is "savings, then card headroom" the right order, or should it name only the
   account you'd actually use?

## Out of scope

Bank connections (slice 16) and automatic matching without a person choosing; AI wording of tips
(slice 17, local only).
