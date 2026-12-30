# Feature: Home (dashboard)

- **Status:** Agreed 2026-11-29 — first version (#40). **Built on the web and the phone.** The owner
  delegated its shape ("I'll leave it to you for the initial version and we can iterate"); this doc
  is the choice.
- **Owner:** Repository owner
- **Last updated:** 2026-12-30 (The month bar: Home chart-first, owner's pick of direction A)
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
*"Nightjar Budget matched 3 things from your bank · Review"* (0.8.0 integration: one line, not one per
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
  `--negative` from 0.9.0, `--color-accent-text` before (the Bills precedent: olive reads as success); goal bars `--color-goal-track`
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

## Redesign (A), 0.9.0

> **Superseded in part by [The month bar](#the-month-bar-chart-first-home), after 0.10.1.** Its
> hero, layout, Coming up, Envelopes, Goals and debt and Accounts sections describe 0.9.0 to 0.10.1;
> where the two disagree, *The month bar* is what is built. Needs you, the lines' rules, first run,
> states and accessibility stand as written here unless *The month bar* says otherwise.

Issue #180, ADR-0085. Phase 2 of `../plans/redesign-a.md`. Mockups: `../plans/redesign-a/home-*.png`.
Tokens are `design/tokens/warm.css`; names below are its roles. This section **amends the Rules
above**: Home now answers *Needs you* in place (ADR-0085), and Coming up lists paychecks. Every
other rule stands: each card reads one existing endpoint and restates its figures, nothing is
summed across cards or currencies, and cards load and fail on their own.

### Layout

- **Desktop (from 64 rem):** the sidebar (phase 1), then a column of at most `--content-max`.
  Full width, in this order: the **hero**, the **check-in line**, the **matched line**, the
  existing **Over by** card when What's left is below zero, and the existing **Tips** card whenever
  there is a tip (redesign-a.md, decision 10: the card-spending tip warns before the month goes over). Then two columns, about
  3 : 2. Left: **Needs you**, **Coming up**, **Envelopes**. Right: **Goals and debt**,
  **Accounts**, **Spending by category**. (0.9.1, owner request #3: *Spending by category* moved to
  the right column, which had ended a screen short of the left, so the two columns end together.)
- **Tablet (48–64 rem):** the same, under the app bar, with the bottom bar.
- **Phone:** one column in the same source order. The nightjar on the hero is hidden; the **+**
  button floats above the bottom bar (phase 1) and opens *Add spending*.
- **Source order is reading order** (unchanged rule). The mockup put the check-in card in the right
  column on desktop and second on the phone; a full-width line under the hero gives both without
  moving anything with CSS.

### The hero

A `--surface` card, `--radius-xl`, `--shadow-2` and `--ring-card`, padded `--space-8` (phone
`--space-5`), the nightjar (`design/mascot/mascot-calm.svg`, `--mascot-lg`, `aria-hidden`) at its lower right.

1. **Greeting** (`--text-small`, `--ink-2`): *"Good morning, Alex · Thursday, August 20"*. The first
   word of `displayName` from `GET /api/auth/me`; morning before 12:00, afternoon before 18:00,
   evening after, by the device clock; the date through the i18n formatter.
2. **The sentence** is the page's `h1` (`--font-display`, `--text-hero-sentence`, `--weight-hero`,
   `--leading-tight`). It restates **What's left**, the product's one "you can spend" figure
   (ADR-0040, ADR-0049, ADR-0064): `left` from `GET /api/periods/{M}/summary`, in its `currency`.
   It never shows another figure and never computes one.

   | When | Sentence | Amount style |
   | --- | --- | --- |
   | `left` > 0 | *You're covered for {Month}, with {left} still free.* | `--brand` |
   | `left` = 0 and `committed` > 0 | *Everything coming in for {Month} is planned.* | — |
   | `left` < 0 | *{Month} is over plan by {−left}.* | `--negative`, with the alert icon |
   | every term zero | *Nothing planned for {Month} yet.* | — |
   | the read failed | *Couldn't load {Month}.* with **Try again** | — |

   The longest case, *"You're covered for September, with $12,345.67 still free."*, is 57
   characters. The amount keeps its own element so a screen reader reads it as one number.
3. **Two short lines** (`--text-body-lg`, `--ink-2`), one fact each: *"Bills, envelopes, debt
   payments and goals are already counted."* and *"11 days to go."* (*"Last day of August."* on
   the last day). The first is left out when every term is zero.
4. **Three figures** (label `--text-small` `--ink-3`; figure `--font-body`, `--weight-bold`,
   `--text-title`, `--numeric`): **Coming in** `income`; **Planned out** `committed` (left out when
   an older server sends none, as today); **Bills still to pay** `billsOutstanding` *of* `bills`,
   left out when `bills` is zero. Phone: two then one, wrapping.

Tap targets: none on the sentence. **How is this worked out?** (`<app-help-toggle>`, key
`home.hero.help`) sits under the figures and holds what used to be the What's left card's
arithmetic line.

### Full-width lines

- **Check-in line** (`GET /api/check-ins/current`, unchanged rules and empty state): a
  `--brand-softer` strip, `--radius-lg`, the `check-cal` icon, *"Weekly check-in · due Sunday"*
  and, on a second line, *"4 small questions are waiting."* from the step counts, then **Start** /
  **Continue** (**Open** for a `VIEWER`). The mockup's *"about 4 minutes"* is cut: no figure on
  the server says how long a check-in takes.
- **Matched line** (`GET /api/bank-pairs` and `GET /api/bill-matches`, unchanged rules, #162/#163):
  the nightjar (`mascot-wink.svg`, `--mascot-sm`), *"Nightjar Budget matched 2 things from your bank"*, and under it
  the names, *"Rent and Cleaner are marked paid."* (at most two names, then *"and 3 more"*), then
  **Review** (opens *Needs you*). **Hide** for a member, as today.

### Needs you (top three)

The *Needs you* page's list, cut to three (`bank-connections.md`, *Redesign (A)*, has the sources,
the order and every card's copy). Header *"Needs you"* with the count badge (`--accent-soft`,
`--accent-ink`) and **See all**; under it *"Only things Nightjar Budget couldn't be sure about."*

Each card is the shared inbox item: `--surface-sunk`, `--radius-md`, an avatar or icon, the question
as its title, one detail line, the amount at the right, at most two answers (primary: a `--brand`
pill; secondary: an outlined pill on `--line-strong`), and, under the answers, **one line saying
what the tap moves** (recommendation 2 in the plan): *"'Yes, mark it paid' takes $184.60 from
Everyday Checking."* An answer calls the same endpoint as on *Needs you* (ADR-0085), then the card
folds away (`--dur-base`, `--ease-out`) and a polite live region says what happened with **Undo**
where the endpoint has one. After an answer that moves money, the hero and Coming up re-read.

**Footer: "Everything else is handled."** (recommendation 3). Under the cards, or alone when there
are none: a check icon and *"Everything else is handled."*, then *"Banks checked 6:00 AM"* from the
newest `lastSyncAt` of `GET /api/bank-connections`, and *"Next check around 12:00 PM"* once the
server sends `nextCheckAt` (#174). Left out entirely where bank connections are not in use.

`VIEWER`: the cards, figures and footer, no answer buttons; *Sort them* stays (it only opens a page).

### Coming up

`GET /api/bills?period={M}` (and `{M+1}` across month end), unchanged, **plus paychecks** from
`GET /api/income?period={M}` (and `{M+1}`): `paychecks` not yet `received`, dated today..today+13.
Overdue bills first, then by date, at most five rows in all. Each row: a `--avatar-sm` icon (the
bill's category icon; `briefcase` for pay), the name, a meta line (*"Was due Aug 10"*, *"Tomorrow"*,
*"In 8 days · into Everyday Checking"* from the source's `accountName`), and the amount:
`expectedAmount` as *−$186.00* in `--ink`, `plannedAmount` as *+$3,200.00* in `--weight-bold`. An
overdue bill adds the chip *Overdue* (`--negative-soft`, `--negative`, alert icon). Header
*"Coming up"*, right-aligned *"Next 2 weeks"*. Empty: *"Nothing due in the next two weeks."*

### Envelopes

`GET /api/envelopes?period={M}`, the existing pick (least left as a share first; at most **four**,
which fit one row on desktop and two by two on a phone). Each is a small jar (`--jar-sm-w` ×
`--jar-sm-h`; the jar's rules are in `envelopes.md`, *Redesign (A)*), the name, and *"$116.70 left"*
or *"Over by $11.20"* in `--negative`. Header **All {n}** opens Budget. Empty: *"No envelopes for
{Month}."*

### Spending by category

Kept from #142, unchanged in what it reads and shows; restyled as a card with `--bar-track`
tracks, `--jar-fill` bars and the category icon per row. The mockup moved it to Budget only; Home
keeps it because the owner asked for it there (owner can move it).

**This month against last (0.9.1).** Under *"July 2026: $1,943.10 in all"*, two bars on one scale:
this month so far (`--chart-2`) and last month in all (`--chart-4`; `--chart-1` and `--chart-3` until the month bar recoloured them), each labelled with its month.
The longer is the full track; each is a ratio through `amountFraction` (`spending` and
`comparedSpending`, both already in the response), so no money is summed. The words above carry
both figures, so the bars are `aria-hidden`. Left out when last month had no spending. The card is
shared, so Budget's copy draws them too. The phone app draws the same two bars, each under its
month's name, in `SpendingByCategoryView` (Home's and Budget's), from `spendingVersus`; hidden
from semantics for the same reason.

### Goals and debt

One card. Up to three goals from `GET /api/goals` (unchanged pick): icon, name, *"$890.00 of
$3,500.00 · by Nov 2027"* (`saved`, `targetAmount`, `targetMonth`), and a bar from
`amountFraction(saved, targetAmount)`, `aria-hidden`. A reached goal shows the chip *Reached*
(`--positive-soft`, check). The mockup's *"25%"* is cut: no field carries it. Then one debt row
from `GET /api/debt-plan` (unchanged): *"Debt-free April 2029"* (the selected strategy's
`debtFreeMonth`) and *"$26,480.00 owed across 3 debts"* (`owed`, `debtCount`), opening the Debt plan.

### Accounts

`GET /api/accounts`, unchanged pick (up to six, no total). Each row: the account type's icon, the
name, and one source chip: **Bank · 6:00 AM** (`--bank-soft`, link icon, from `bank.lastSyncedAt`)
or **By hand** (`--by-hand-soft`, pencil icon), with the date once accounts carry `lastActivityOn`
(API gap). The balance at the right, a foreign currency with its code after it (*€1,200.00 EUR*).
Under the rows, *"Net worth"* and `netWorth` from `GET /api/net-worth`, opening Net worth (hidden
when `assetCount` is 0 or on error, as the old card was). Small sparklines per account are
recommendation 5 in the plan and wait on an API gap.

### States

- **Loading:** each card draws its own shape in `--surface-sunk` blocks; the hero keeps the
  greeting and shows a block where the sentence goes. Nothing pulses under reduced motion.
- **Error:** per card, *"Couldn't load this"* and **Try again** (unchanged).
- **First run** (`GET /api/accounts` is empty): the welcome replaces the cards. *"Welcome, Alex"*
  (`h1`), *"Let's set up your household."*, *"Three steps. Stop any time and pick up later."* Then
  three numbered cards, each ticked when its read is non-empty:
  1. *"Add where your money lives"* · *"A checking account, a card, savings."* · **Add an account
     by hand** and, where bank connections are in use, **Link a bank** · note *"Some accounts, like
     many mortgages, can't link. They work by hand."* (accounts)
  2. *"Tell it what comes in and goes out"* · *"Your paycheck and regular bills."* · **Add a
     paycheck**, **Add a bill** (income, bills)
  3. *"Fill your first envelope"* · *"Money for things that change week to week."* · **Add an
     envelope** (envelopes for `{M}`)

  Footer: lock icon, *"Your numbers stay on your server."*, *"Nothing is sent anywhere unless you
  switch it on."* Once step 1 is done the normal Home shows, with a slim line under the hero,
  *"Set-up: 1 of 3 done"* · **Continue**, until all three are. The mockup's *"about ten minutes"*
  is cut. A `VIEWER` sees *"Your household is still being set up."* and no buttons.
- **Nothing planned this month** (accounts exist, every term zero): the hero's empty sentence, and
  **Add a paycheck** under it for a member (a link to Bills & income).
- **VIEWER:** every card and figure; no answer buttons; check-in reads **Open**; no Hide.

### Accessibility

The hero sentence is the `h1`; each card is a `section` named by its `h2`. The nightjar, jars, bars,
avatars and badges are `aria-hidden`; their meaning is always in text beside them. Answers are
`button`s at least `--touch` tall; the card's note is tied to its primary button with
`aria-describedby`. At 200 % text the three hero figures wrap to one per line and nothing clips.

### Phone

Same cards, same order, same copy, from `tokens.dart`. The hero's figures wrap two and one. Pull to
refresh re-reads every card. The app bar's inbox icon shows the *Needs you* count and opens it.

### Tests

Web spec and Flutter widget test per card (figures to the cent, empty, failure isolated); each
answer calls its endpoint with the page's body (one test per kind, shared with *Needs you*); a
`VIEWER` sees cards with no buttons; the hero's five sentence cases; the first-run steps tick from
their reads. Goldens: Home light and dark at 390 and desktop; first run. `tools/ui/specs/app/home.spec.ts`
gains the hero, an answer with Undo, first run and a `VIEWER`. User guide: *see-how-your-month-is-going*
and *see-whats-left-this-month* are recaptured.

### As built (phase 2)

- **What moved where.** The *What's left* card is now the hero; its arithmetic sits behind the
  hero's help toggle (`home.hero.help`). The *Net worth* card and its sparkline became the last line
  of **Accounts**, shown once the household records an asset; the chart stays on `/net-worth`. The
  *Goals* and *Debt* cards became one **Goals and debt** card. Home's bank lines became the
  **matched line** (Review opens `/needs-you`). The envelopes card's *Add to this month* is gone:
  that is the Budget page's job, and first run's step 3 links to `/budget`.
- **Needs you on Home** is the same component and store as the page (`features/needs-you/`), cut to
  three with `limit`, so an answer on Home calls the same endpoint with the same body. After any
  answer lands, the hero and Coming up read again.
- **First run** is *every account archived, or none*. The setup line (*"2 of 3 set up"*) shows until
  the three reads say done.
- **Next bank check** is the soonest connection's `nextCheckAt` (#174, already sent). With none
  scheduled, or from an older server, the footer shows only the last check.
- **Tips** show on both clients whenever the advice read has one, whatever the hero says; Over by
  only when What's left is below zero. Home offers Pay and no Dismiss, as before.
- **The badges** (sidebar, app bar, More) read `GET /api/needs-you/summary` and add the bills kept
  by hand this device shows; a server without the summary gets the reads added up, as in phase 1.
  *Needs you*'s own heading and Home's card count the cards they list.
- **Phone, as built.** `lib/features/home/`. Same cards and order: hero (`HeroCard`), set-up line,
  check-in line, matched line, *Needs you* cut to three with *See all* (`/more/needs-you`), Coming up
  (bills and paychecks, overdue first, five at most; a failed paycheck read leaves the bills),
  Envelopes (four small jars, two by two), Spending by category, Goals and debt, Accounts (with its
  bank or by-hand chip, and net worth once there is an asset). Home's sparkline is gone, as on the
  web. First run replaces the cards with the welcome and three steps; a `VIEWER` gets the
  being-set-up line and no buttons. Any write re-reads every live read, so balances, envelopes and
  spending follow *It's paid* and Undo. The app bar's inbox icon is the shell's: it reads
  `needsYouCountProvider`.

## The month bar: chart-first Home

The owner found Home too wordy and asked for graphics first, with some words. A design pass offered
three directions; the owner chose **A, the month bar**. This section is what is built after 0.10.1,
on the web and the phone. **No server change**: every chart is drawn from a field an endpoint Home
(or the page a card opens) already reads, and every rule above stands: each card restates its own
endpoint's figures, nothing is summed across cards or currencies, What's left leads, cards load and
fail on their own, and Home writes only through *Needs you* (ADR-0085).

### Order and layout

Same cards, same order, on every width. Source order is reading order; nothing is moved with CSS.

1. **Hero** (full width): the date, the headline, three figures, the month bar, the help toggle.
2. **Set-up line**, while set-up is not done (unchanged).
3. **Two compact lines**, side by side where there is room: the check-in line and the matched line.
   Either one fills the row when the other has nothing to say.
4. **Over by** and **Tips** (unchanged: kept by decision 10 of the redesign plan).
5. **Needs you** (about 7/12) beside **Goals and debt** (about 5/12).
6. **Coming up**, the full width.
7. **Envelopes**, **Spending by category** and **Accounts**, a third each.

The web lays each band out as a wrapping flex row: a card that is not drawn (no *Needs you*) lets
its neighbour take the row, and a band's cards stretch to one height, so no band leaves a gap. The
page keeps the shell's width (`.page`, 60 rem), like every other page. Below 48 rem, one column.
The phone is one column in the same order.

### The hero

- **Date line** (`--text-small`, `--ink-2`): *"Thursday, August 20 · 11 days to go"*
  (`home.hero.when`; *"1 day to go"*, *"Last day of August"*). It replaces the greeting.
- **Headline** (the page's `h1`, Fraunces): `left` from the summary, the amount in its own element
  at `--text-hero`, then the words at `--text-hero-sentence`.

  | When | Headline | Amount |
  | --- | --- | --- |
  | `left` ≥ 0 | *{left} left for {Month}* (`home.hero.left`) | `--brand`; `--ink` at zero |
  | `left` < 0 | *{−left} over plan* (`home.hero.overPlan`), alert icon before it | `--negative` |
  | every term zero | *Nothing planned for {Month} yet.* | — |
  | read failed | *Couldn't load {Month}.* and **Try again** | — |

  The old sentences (*"You're covered…"*, *"Everything coming in… is planned."*, *"… is over plan
  by …"*) and the *"already counted"* line are gone: the bar shows what is counted.
- **Figures**, beside the headline from a 60 rem hero, under it otherwise (two to a row on a
  phone): **Coming in** `income`; **Planned out** `committed` (left out from a server without it);
  **Bills to pay** `billsOutstanding` alone, left out when `bills` is zero. (No *"of {bills}"*: that
  total counts the bills that pay a debt, which the bar files under *Debt payments*, so it never
  matched the bar's *Bills* and read like a mistake.)
- **The month bar** (below).
- **How is this worked out?** (`home.hero.help`), as before. With nothing planned, **Add a paycheck**
  for a member instead.

### The month bar

One wide track of the month's income, filled by the parts of `committed` the summary already sends
(ADR-0049, ADR-0064), each a ratio of the whole through `amountFraction` (web
`features/home/data/month-bar.ts`, phone `monthBar` in `home_cards.dart`):

| Part | Field | Drawn |
| --- | --- | --- |
| Bills | `billsExcludingDebts` | `--chart-3` (slate) |
| Envelopes | `envelopesAllocated` | `--chart-4` (plum) |
| Debt payments | `debtPayments` | `--chart-2` (apricot) |
| Goals | `goalsSetAside` | `--chart-5` (teal) |
| Moved to investments | `movedToInvestments` (#161), when above zero | `--chart-6` (navy) |
| Overspent | `overPlan`, when above zero | `--negative`, hatched 135° |
| Not in plan | `notInPlan`, when above zero | `--negative`, hatched 45° |

**Colours (owner request after 0.10.1).** Each part has its own chart token, so neighbours can be
told apart; `--chart-4/5/6` were added to the design system for it (`design/README.md`). The four
common parts (`--chart-2/3/4/5`) pass the dataviz validator **all-pairs** in both themes (worst CVD
ΔE 9.6 light, 9.9 dark; normal-vision ΔE 17.2 light, 17.6 dark), so a zero part dropping out never
puts two hard-to-tell colours side by side. `--chart-6` (investments, rare) passes against goals,
debt payments and the negative colour; `--chart-1` is not used, because beside `--chart-2` or
`--chart-3` it falls under the floors in dark. Spending past the plan is the negative colour as a
texture, so it can sit beside apricot (which it is close to in dark) and still read differently.
The validator still flags the system's muted chroma and its dark lightness band; separation, 3:1
contrast, the 2 px gaps and the words carry the meaning.

- **Covered:** the track is `income` long; the empty end is `left`, pinned *"Left $25.90"* above it.
- **Over plan:** the track is `committed` long. A 2 px `--ink` mark stands where `income` ends, with
  the alert icon and *"Coming in $3,640.00"* in `--negative` above it, and everything past the mark
  is hatched (`--negative` on `--negative-soft`, 45°).
- Parts are split by 2 px surface gaps and named in words under the bar, each with a swatch in its
  colour: on a wide hero each label sits under its part when every part is at least 7 % of the
  track; otherwise (and on every phone) as a list, two to a row, each with its amount and a thin bar
  of its share in the same colour. *Overspent* and *Not in plan* are worded in `--negative` and
  hatched, so colour is never the only sign.
- **Text equivalent.** The drawing is `aria-hidden`; a visually hidden table (web) or one semantics
  label (phone) states *"August: what comes in and where it is planned"*, Coming in, each part and
  Left, every figure as the summary sent it.
- **Nothing planned:** a dashed outline saying *"Your paychecks and bills fill this bar"*.
- **Older server** (no `committed`, `billsExcludingDebts` or `debtPayments`): no bar; the headline
  and figures stand.
- Nothing is summed: the parts add to `committed` on the server, which is why the bar and the
  figures cannot disagree.

### Compact lines

- **Check-in line**: unchanged copy and rules, drawn as a compact row.
- **Matched line**: *"2 matched from your bank"* (`bank.home.matched`, was *"Nightjar Budget matched
  2 things from your bank"*), the names under it, **Review**, and **Hide** for a member.

### The cards

- **Needs you**: unchanged, less its lede line (*"Only things Nightjar Budget couldn't be sure
  about."*): one short line per card at most, and the footer already says it. A `VIEWER` sees no
  answer buttons.
- **Goals and debt**: up to three goals (unchanged pick), each with the `target` avatar, its line and
  its bar. Then the debt row (unchanged words) and **a payoff line**: the plan currency group's
  selected strategy's `series` (balances, already in `GET /api/debt-plan`), drawn from its first
  balance down to zero in `--chart-2` with a soft area, axis *"Now"* and the debt-free month. Named
  *"What's owed on the plan: $26,480.00 now, nothing by April 2029"*. Drawn only when the plan has a
  `debtFreeMonth` and at least two points. Empty: an outlined empty track and *"No goals yet"*.
- **Coming up**: everything in today..today+13 (the five-row cap is gone: each day has a place), plus
  overdue bills. *Money in* (`--chart-3`) and *Money out* (`--chart-2`) keyed above.
  - **Web, from a 40 rem card:** a timeline. An *Overdue* stop (negative chip) at the start, then
    fourteen day stops on one axis, *Today* as a dark pill, a month's first day as *"Sep 1"*.
    Paychecks stand above the axis on a `--chart-3` stem, bills below on a `--chart-2` stem
    (`--negative` for overdue); each shows its name and signed amount, a bill its **Pay at** link
    (#49). At most three per side per day, then *"+2 more"*.
  - **Narrower, and the phone:** the same stops as a rail of dates (*"Friday, Aug 21"*), each with
    its items: a dot in the direction's colour, the name, the signed amount. Empty days are left out.
  - The list is an `ol` named *"Coming up in the next two weeks"*; each stop's date is text (the
    axis number is `aria-hidden` beside a full date). Direction is said by place and sign (+ / −),
    never by colour alone.
  - Empty: the axis with *Today* and fourteen ticks, and *"Nothing due in the next two weeks"*.
- **Envelopes**: the same four, each a bar of what is left: name, *"$116.70 left of $400.00"*
  (`home.envelopes.leftOf`), a `--jar-fill` bar (`--jar-low` under a fifth), and over budget an
  outlined bar in `--jar-over` with the alert icon and *"Over by $11.20"*. Footer: *"Bars show what's
  left in each envelope."* Empty: three outlined empty tracks and *"No envelopes for August"*. The
  jars stay on Budget.
- **Spending by category**: unchanged (#142 and 0.9.1's this month against last), except that the
  this-month bar is `--chart-2` and last month's `--chart-4` (was `--chart-1` beside `--chart-3`,
  under the normal-vision floor in dark). Budget's copy of the card changes with it.
- **Accounts**: rows gain the account type's avatar, the balance on the name's row. A card with a
  `creditLimit` adds a bar of what it owes (its balance below zero) against the limit, in
  `--chart-2`, and *"of $5,000.00 limit"*; past it, the bar is full in `--negative` with the alert
  icon and *"Over the $500.00 limit"*. Net worth (still only with an asset) gains a sparkline from
  `GET /api/net-worth/history?range=all`, the endpoint the Net worth page reads, asked only once the
  figure shows; named *"Net worth: {first} on {day}, {last} today"*; left out on a 404 (an older
  server), on any failure, or with fewer than two points. Header **All {n}** on both clients.

### Colour

Money in is `--chart-3`, money out `--chart-2` (ΔE 12.7 or more between them in both themes by the
dataviz validator, which also flags `--chart-3`'s low chroma: it stays because position, sign and
words carry the meaning). `--chart-1` and `--chart-2` are never drawn side by side as series (ΔE 5.4
in dark for deuteranopia), nor `--chart-1` and `--chart-3` (normal-vision ΔE 9.9 in dark). The
month bar's colours are under *The month bar* above.

### What the design had that is not built

- **Rent on September 1 in the mock-up's timeline**: the web's UI fixtures answer no bill for that
  day, so the web screenshots show none; the phone's recorded fixture has it, and its rail shows it.
  Both draw whatever the bills reads return.
- **Endpoint dots on the sparklines** (hollow start, filled end): left out; the SVG stretches to its
  card, which would draw them as ellipses.
- **The desktop width**: the mock-up's main column is the shell's page width, as built; Home does
  not widen past it.
- **Category icons on spending rows** stay as they were (shared with Budget's copy of the card).

### Phone, as built

`lib/features/home/presentation/home_screen.dart` and `home_charts.dart` (`MonthBarView`, `Meter`,
`GhostTrack`, `Sparkline`, `EmptyAxis`), domain in `home_cards.dart` (`monthBar`, `comingUpStops`,
`cardLimit`). `PeriodSummary` gains the optional `billsExcludingDebts` and `debtPayments`, and
`Account` the optional `creditLimit`, all already sent by the server. The rail stacks the date over
its items at large text. Pull to refresh also re-reads net worth history when it is shown.

### Tests

Web: `month-bar.spec.ts` (parts, over plan, older server), `home-cards.spec.ts` per card (figures,
empty, over, text equivalents, limit bar, payoff and net worth lines), `home.page.spec.ts` (order,
history read only with a figure, failures), and `tools/ui/specs/app/home.spec.ts` at 1440 and 390,
light and dark, over plan, empty and first run. Phone: `home_cards_test.dart`, `home_test.dart`, and
goldens `home`, `home-over`, `home-month-bar` (2× text), `home-coming-up`, `home-lower`, `home-envelopes`, `home-empty` and the
rest of `home_golden_test.dart`.

### Upgrade

No migration and no API change. An existing install opens on the new Home. A phone a release behind
keeps its old Home; a new phone on an older server draws no month bar where `committed` or its parts
are missing, and no net worth line where the history endpoint answers 404.

