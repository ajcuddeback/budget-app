# Feature: Money flow

- **Status:** Agreed 2026-11-28 — step 1 shipped on the web and the phone; the rest in the order below (#23, #24, #30, #31)
- **Owner:** Repository owner
- **Last updated:** 2026-11-28
- **Related:** ADR-0045 (this rule), ADR-0033 (transfers), ADR-0035, ADR-0043, ADR-0044, `transactions.md`,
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
action, so the common case stays one tap. Leaving it empty records the plan item alone. The memory
is **per person, on the device** (the web keeps it in the browser, the phone in a file of its own,
each under the signed-in user's id; the phone's goes when that person signs out); it is never
server state, so one member's habit is not another member's default.

The account must be the household's (`404` otherwise), open (`409 account-archived`) and in the
plan item's currency — the household's — or the save is refused with `400 validation-failed`,
reason `currency-mismatch`. Both records are written in one database transaction, or neither is.

## Linked pairs

A plan item **owns** a transaction it recorded (`recorded_transaction`), and only **links** to one
that already existed (put in an envelope, a check-in's charge).

- **Envelope entry + the transaction "Paid with" recorded** are one purchase. Changing the date,
  amount or payee on either changes both; deleting either deletes both. A transaction made into
  money arriving is refused while it is in an envelope.
- **Bill payment + the transaction "Paid from" recorded.** Re-stating the payment keeps the
  transaction in step (an older phone that sends no account keeps the link); naming another
  account moves it. **Mark as due**, **Skip** and **Forget** delete it. Deleting the transaction
  leaves the bill paid, no longer linked. It can't also go in an envelope
  (`409 transaction-recorded-by-bill`): one plan item per recorded transaction.
- **A row linked from a bill payment is never paired into a transfer** (`409
  transfer-leg-pays-bill`), as a row in an envelope is not. A recorded row that is already half of
  a transfer counts as merely linked: un-paying only unlinks it, and naming an account or
  re-stating the payment is refused (`409 bill-payment-linked`) rather than recording it twice.
  Naming an account on a payment merely linked to a charge is refused the same way.
- **A link the plan item did not make** is never deleted by it: deleting the entry only takes the
  transaction out of the envelope, and un-paying a bill only unlinks it. Deleting a linked
  transaction leaves the entry and its amount, as it always has.
- Deleting a whole envelope or bill deletes no transaction: the money was spent.

## Card items

- A spending transaction on a `CREDIT_CARD` account is a **card item**. It is **unpaid** until a
  payment into the card covers it.
- **Pay from** opens a sheet listing the card's unpaid items. Entering an amount ticks the oldest
  first; the person can change the ticks. Saving records one transfer and marks exactly the ticked
  items paid by it; an amount that covers part of an item leaves it unpaid with what is still owed.
  **Pay the whole balance** ticks every item.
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
  - **Over by** — when unplanned passes what's left, shown **where each charge actually is**, not
    in a fixed order:
    - paid from a bank account: *"$140 more than planned came out of SoFi Checking"*, with the
      option to cover it from savings;
    - left on a card: *"$90 more than planned is on the AMEX, due Dec 15"* — a valid choice, flagged
      only when expected income before the due date won't cover it, because that is when interest
      starts (#31).
- Tips (#31) are worked out from these same figures and always show their arithmetic.

## Imports and double counting

Something recorded by hand ("Paid from SoFi", a card payment, a goal transfer) will also arrive in
the next statement import. The import preview looks for existing transactions in the same account
with the same amount and a date within 3 days. **It never merges on its own:** each likely match is
shown as a question — *"Looks like the $120.00 payment to AMEX you recorded on Nov 3. Same one?"* —
with **Same** (one record: the bank's date and payee text fill in, the links stay) and **Different,
keep both** (for a payment that really was made twice). Rows with no likely match import as new.

## What each screen says about the others

- Every main page opens with one line saying what it is for and how it connects:
  - Bills: "Bills are what you plan to pay. Mark one paid from an account to record the payment."
  - Envelopes: "Envelopes are what you've decided to spend. Log spending paid with an account to
    record it there too."
  - Transactions: "Transactions are what actually happened in your accounts. Put one in an
    envelope to count it against your plan."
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

## Decisions

1. **Import matching** (owner, 2026-11-28): same amount within 3 days, and always asked — never
   merged silently.
2. **Over by** (owner, 2026-11-28): follows the account each charge was paid from; money left on a
   card is a choice, flagged only when it can't be paid by the due date.
3. **Pay from** (owner, 2026-11-28): the sheet opens with the oldest unpaid items ticked up to the
   amount, the ticks can be changed before saving, and "Pay the whole balance" ticks every item.

## Out of scope

Bank connections (slice 16) and automatic matching without a person choosing; AI wording of tips
(slice 17, local only).
