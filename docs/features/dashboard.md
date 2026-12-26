# Feature: Home (dashboard)

- **Status:** Agreed 2026-11-29 — first version (#40). **Built on the web and the phone.** The owner
  delegated its shape ("I'll leave it to you for the initial version and we can iterate"); this doc
  is the choice.
- **Owner:** Repository owner
- **Last updated:** 2026-12-19 (Spending by category card, #142)
- **Related:** ADR-0040 (one "what you can spend" figure), ADR-0044, ADR-0022 (no cross-currency
  sums), `bills-and-income.md`, `envelopes.md`, `accounts.md`, `goals.md`, `debt-plan.md`,
  `weekly-check-in.md`, `money-flow.md`, `mobile-app.md`
- **Designs:** canvas artboards *Home — this month*, *Home — dark* (390) and *Web home*, light and
  dark. Described below in words; do not open the canvas to build this.

## Purpose

One screen that answers "how is this month going, and does anything need me?" without visiting
five pages. Common to budgeting apps: a month figure, bills coming up, budgets running low,
balances, goal and debt progress, a to-do. Every card here is a **window onto a page that already
exists**: it shows that page's own figures and opens it.

## Rules

- **Home writes nothing.** No Mark paid, quick add or Start on Home; every write stays on its own
  screen. So a `VIEWER` sees exactly what a `MEMBER` sees, except the check-in card's button label.
- **Each card reads one existing endpoint and restates its figures, never re-derives them.** No
  card adds up another card's numbers, and no figure is summed across currencies (ADR-0022).
- **The month is the device's own** (`YearMonth` of the device's today, as Bills & Income does).
- **Home leads with What's left, not Safe to spend** (ADR-0040 follow-up). The glossary and
  `../domain/model.md` name What's left as the product's one "you can spend" figure; a
  balance-based *Safe to spend* is not built.
- **Cards load and fail independently.** A failed read shows "Couldn't load this" with Try again in
  that card only, as the check-in prompt already fails silently without breaking the ledger.

## Cards, in order

Same cards, same fields, same order on every viewport (`design/README.md` rule 1).

| # | Card | Reads | Shows | Empty state | Tap opens |
|---|---|---|---|---|---|
| 1 | **Check-in** | `GET /api/check-ins/current` | The existing prompt: "Due Sunday. 3 charges waiting on a category." from the `CATEGORIZE` step's counts; **Start now** / **Continue** | Hidden when the week is `COMPLETED` (unless bank or bill questions still need you, #163: then it reads *"n waiting on you."* with **Open**), or on any error | `/check-in` |
| 2 | **What's left** | `GET /api/periods/{M}/summary` | `left` as the headline, negative rendered negative; "£3,200.00 income − £2,363.00 committed" from `income` and `committed` when the server sends it (ADR-0049); the sentence "£266.00 of £1,200.00 still to pay" from `billsOutstanding` and `bills`, left out when `bills` is zero | Every term zero: "Nothing planned for November yet" | `/bills` |
| 2a | **Over by** and **Tips** (#30, #31, 0.7.0) | `GET /api/periods/{M}/advice` | Under What's left, when it is below zero: where the shortfall came from, by account (`money-flow.md`, "Over by"). Then a **Tips** card with the current tips and their arithmetic, each with **Pay** (a link to the card's page with `?pay=`, for an owner or member) and **no Dismiss**, because Home writes nothing | Both hidden when there is nothing to say, on any error, and on an older server (404) | `/bills` |
| 3 | **Spending by category** (#142, 0.6.10) | `GET /api/reports/spending-by-category?from={M}&to={M}` | A horizontal bar chart of this month's spending so far, by top-level category. [Below](#spending-by-category-137) | "No spending yet in December" | `/insights` |
| 4 | **Coming up** | `GET /api/bills?period={M}`, plus `{M+1}` when the window crosses month end | `DUE` occurrences that are `overdue` or due within today..today+13, overdue first then by date, at most 5: name, date ("In 3 days"), `expectedAmount`, an **Overdue** tag | "Nothing due in the next two weeks" | `/bills` |
| 5 | **Envelopes** | `GET /api/envelopes?period={M}` | The 3 unarchived envelopes with least left as a share of their amount (`core/money.ts#amountFraction`; a zero amount, which it returns `null` for, sorts first; ties by name): "£42.10 left of £750.00" or "Over by £18.00"; "All envelopes (8)" | "No envelopes for November" | `/envelopes` |
| 6 | **Accounts** | `GET /api/accounts` (open only) | Up to 6 accounts, name ·•lastFour · `balance`, in the endpoint's order, grouped by currency (in currency-code order, as Accounts does) only when the rows shown are in more than one; **no total or subtotal**; "All accounts (9)" | "No accounts yet" | `/accounts` |
| 7 | **Goals** | `GET /api/goals` (open only, first page) | Up to 3, not-reached first, else the server's order (soonest target month): the shared goal row, "£890.00 of £3,500.00" and its bar | "No goals yet" | `/goals/{id}` per row; header to `/goals` |
| 8 | **Debt** | `GET /api/debt-plan` | The plan currency's group: `owed`, `debtCount`, and the selected strategy's `debtFreeMonth` ("Debt-free March 2029", the debt plan's own wording); "and debts in 1 other currency" when `mixedCurrency` | Hidden when `debtCount` is 0. No `debtFreeMonth` (below minimums): owed only, "See the plan" | `/debt-plan` |
| 9 | **Net worth** | `GET /api/net-worth` | `netWorth` as the headline and the sentence "Assets £… · accounts £… · debts £…" from its three parts, in the base currency only (`assets.md`) | Hidden when `assetCount` is 0, or on any error (an older server has no endpoint) | `/net-worth` |

### Spending by category (#142)

The owner asked for a bar chart on Home of where the month's spending is going. It is a window onto
Insights' *Where {month} went* card: the same endpoint and the same figures, drawn as bars.

- **Reads** `GET /api/reports/spending-by-category?from={M}&to={M}`, the endpoint Insights already
  calls on web and phone. **No server change.**
- **Currency.** The group whose `currency` is `baseCurrency`; if there is none, the first group.
  Other groups are never summed or converted (ADR-0022): a line says "and spending in 1 other
  currency" / "in {count} other currencies", as the Debt card does.
- **Headline.** "{amount} spent so far in {month}", from the group's `spending`. Under it,
  "{last month}: {amount} in all" from `comparedSpending`, left out when that is zero.
- **No percentage change on Home.** The endpoint compares the range with the one before it, so a
  month in progress would be set against a whole month, and *"down 40%"* on the 10th means nothing.
  Insights keeps the change for completed months; Home states both totals and lets the reader judge.
- **Bars.** One row per **top-level** category with a non-null `share` (positive spending), in the
  server's order (largest first), **at most 6**. Each row: the name (its own `dir="auto"` element),
  the amount, and a bar. A bar's length is the row's `spending` as a fraction of the **first** row's,
  through `core/money.ts#amountFraction` (the phone's equivalent), a dimensionless ratio, so the
  largest category fills the track. A non-zero bar is at least 2px so a small category stays visible.
  Children are not shown; Insights opens them.
- **More.** When more rows qualify than are shown, "All categories ({count})" links to Insights.
  Nothing is summed into an "Everything else" row: Home never adds figures (Rules).
- **Needs a category.** When `uncategorised.count > 0`: "{amount} needs a category ({count})",
  linking to Transactions' uncategorised filter (web) or Transactions (phone).
- **Empty.** No qualifying row and no uncategorised spending: "No spending yet in {month}".
- **Accessibility.** The rows are a list (`ul`) named "Spending by category in {month}, largest
  first"; every name and amount is text. The bars are `aria-hidden`: they draw only what the row
  text already says, the reporting proportion-bar rule. Colour carries nothing on its own.
- **Tokens.** Bar fill `--color-accent`, track `--color-goal-track`, `--radius-sm` ends, bar height `--space-2`, row gap `--space-3`; dark mode from the
  tokens' dark block. Phone: the app theme's matching colours, no literals.
- **Position.** Third, after What's left: "how is the month going" reads income, then where it
  went. Desktop: second in the left column, under What's left. Narrow and phone: one column, in
  the table's order. The source order is the reading order at every width; no card is moved with
  CSS `order`, so keyboard and screen-reader order match what is on screen.
- **VIEWER** sees it unchanged; it has no control.
- **Older server.** The endpoint exists since reporting shipped; a failed read shows the card's own
  "Couldn't load this".

**Matched on its own (#162, #163).** Under the check-in card, **one** line while anything matched
on its own is unreviewed: the bank's paired transfers and card payments (`GET /api/bank-pairs`)
and bills marked paid by their statement name (`GET /api/bill-matches`), counted together:
*"Budget Owl matched 3 things from your bank · Review"* (0.8.0 integration: one line, not one per
feature). **Review** opens *Needs you*, which lists both under *Matched from your bank*, each with
**Undo**; **Hide** (a member) dismisses the pairs and marks the bills reviewed. Nothing is drawn
with none, or against a server without the routes. Home has no other surface for either: the
questions are in Needs you, counted on the check-in card.

**Check-in's "needs you" items stay in the check-in.** Home shows the count the prompt already
shows and a button into the check-in; it does not list or answer items. Answering is a versioned
write into a draft (`weekly-check-in.md`, The draft), and a second place to answer would split the
check-in. The prompt **moves** from the top of Transactions to Home: it is the same component, and
showing it in both places would show it twice to someone who opens the app on Home.

**VIEWER.** Every card and figure, identical. The check-in card's button reads **Open** (a
`VIEWER` may read a check-in, not start one). No empty state carries an "add" link for anyone: the
card's heading opens its page, where adding happens.

## Endpoint decision: compose, no new endpoint

Home makes nine or ten parallel `GET`s to endpoints that exist, are household-scoped from the
caller's membership, and are what the linked pages already call. **No server change.**

- *Correct:* `PeriodController` exists as one endpoint so a headline cannot disagree with blocks
  summed beside it. Home never sums: the headline comes from the summary itself, and each other card
  shows its own endpoint's figures. The same figures as the page each card opens, by construction.
- *Fast enough:* a self-hosted instance, small households, independent requests that render as they
  land. The heaviest, `/api/debt-plan` (both projections), is what the debt page already loads.
- *Rejected:* a `GET /api/home` aggregate. A new contract that can only grow (CLAUDE.md #11),
  duplicating seven response shapes, and a second place each figure is assembled. Revisit only with a
  measurement showing Home is slow; the choice is reversible.

## Web

- **Route `/home`**, first in the nav; `/` lands there instead of `/transactions`. Header: "November
  2026 · day 29 of 30" through the i18n date formatters, as the page's `h1`. Each card is a
  `section` named by its `h2`, and the heading is the link to the card's page.
- **The nav is the phone's tabs (#91):** Home, Transactions, Budget, Accounts and **More**, on one
  row at every width. More is a `<details>` menu with every other page in the phone's More order
  (Check-in first, Admin only for the instance admin, What's new last). **Banks** is listed only where
  bank connections are in use (0.8.0, the phone's rule too): `GET /api/bank-connections/status`, read
  at sign-in and each time More opens, says the Admin switch is on (or has no switch: an older
  server), the notice was accepted, or a bank question is waiting. Net worth (Home's card, Assets)
  and Import (Transactions, each account's menu) are reached from their pages, not More. It closes on Escape (focus
  back on More), on a click outside and on navigation, and More is underlined while one of its pages
  is open. Sixteen links on two rows hid the Planner.
- **Desktop (from 48rem, the debt plan's breakpoint):** two columns. Left: Check-in (full width
  above both columns when shown), What's left, Coming up, Envelopes. Right: Accounts, Goals, Debt.
  **Narrow:** one column in the table's order.
- **Tokens only:** cards are the existing `.card` class (`--color-surface`, `--radius-lg`,
  `--shadow-sm`, `--space-6` padding) on `--color-bg`, gaps `--space-4`; headings `--font-heading`; secondary text
  `--color-muted`; dividers `--color-divider`; a negative `left` and "Over by" in
  `--color-accent-text` (the Bills precedent: olive reads as success); goal bars `--color-goal-track`
  and `--color-accent-2`. The headline reuses Bills' What's left style rather than a new font-size
  (no type scale exists, `design/README.md`). Dark mode follows from the tokens' dark block; check
  both themes at both viewports with `tools/ui-check.sh`.
- Payee, bill, account, envelope and goal names render in their own `dir="auto"` element.

## Phone

- **Bottom navigation becomes Home, Transactions, Bills, Accounts, More.** Home is the first tab and
  where sign-in lands (`redirectFor` sends a signed-in member to `/home`, not `/transactions`).
- **Check-in moves to the top of More.** The canvas reaches the check-in only from the home card,
  and Home's check-in card is its everyday entry; it is used weekly, while Accounts, Bills and
  Transactions are opened daily. Its route becomes `/more/check-in`; nothing outside the app links
  to it.
- The same nine cards, one column, same order and empty states, light and dark, at text 2×, from
  the app's theme (no literal colours). Pull to refresh re-reads every card. Taps go to the tab or
  More entry each card names; a goal row to `/more/goals/:id`.

## Upgrade

- **Existing install:** no migration, no API change. The web opens on Home instead of the ledger;
  bookmarks to `/transactions` and every other route still work. The check-in prompt is on Home, not
  above the ledger.
- **Older phone, upgraded server:** unchanged, because the server did not change: same tabs, same
  landing on Transactions.
- **New phone, older server:** Home reads only endpoints the phone already calls on its own
  screens, so it needs nothing newer than they do; the server-first rule is met trivially.

## Out of the first version

- **Writes on Home** (Mark paid, quick add, Add transaction): one tap away on their own screens;
  keeping Home read-only keeps the `VIEWER` case trivial. First candidate to iterate on.
- **Safe to spend / runway to payday, and paydays in Coming up:** a second "what you can spend"
  figure is what ADR-0040 refused; paydays add a third bills-like source to one card.
- **The debt plan's "4 months earlier" delta:** slice 10 stores snapshots but no endpoint reads one.
- **Income vs spending chart and recent transactions:** they live on Insights and Transactions.
  (Spending by category joined Home in #142.)
- **"Running over your usual pace" nudges:** reporting decision 7 refused a baseline.
- **Greeting, Owl, customisable or reorderable cards, unplanned spending** (`money-flow.md` step 5,
  not built), **card items and due dates** (step 2, not built).

## Edge cases

- **Overdue from an earlier month** is not on Home: the summary and bills reads cover `M` (and `M+1`).
  Bills & Income for that month still shows it.
- A **Coming up** row in next month opens Bills & Income on the current month; it is one "next" away.
- A household with **no envelopes this month but some last month** sees the empty state; `/envelopes`
  opens on the latest month itself.
- Goals and accounts in other currencies show their own currency per row and are never summed.

## Testing notes

- Each card: its figures equal the endpoint's to the cent (web spec, Flutter widget test), its empty
  state, and its failure isolated from the others.
- A `VIEWER` sees every card and no write control; Check-in reads **Open**.
- `/` and the phone's sign-in land on Home; More lists Check-in first; `/transactions` deep links work.
- Screenshots at 390 and desktop, light and dark, read (CLAUDE.md #8); user guide page from the
  running UI (CLAUDE.md #12).
