# Feature: Planner (what-if scenarios)

- **Status:** Built (#54, target 0.6.0): the load/compute seam, scenarios and their changes, the
  one-month comparison, apply-back, the web `/planner`, and the phone's More -> Planner. What exactly
  shipped, and what did not, is under [As built](#as-built), [As built (web,
  #54)](#as-built-web-54) and [As built (phone, #54)](#as-built-phone-54).
- **Owner:** Repository owner
- **Last updated:** 2026-12-24 (future months leave out paid-off debts, #84; the next 12 months, #86)
- **Related:** ADR-0032 (occurrences are projected), ADR-0044 (income is effective-dated),
  ADR-0049 (What's left is income less committed), ADR-0051 (repeating envelopes), ADR-0052 (the
  plan's extra is committed), ADR-0036 / ADR-0043 / ADR-0046 / ADR-0047 (the ladder's rules),
  ADR-0053 (today in the instance's time zone), ADR-0006 (money), ADR-0017 / ADR-0026 (household
  scoping), `bills-and-income.md`, `envelopes.md`, `goals.md`, `debt-plan.md`, `money-flow.md`,
  `dashboard.md`, `mobile-app.md`, ADR-0061 (a scenario is an overlay of changes), ADR-0081 (a
  future month leaves out the debts the plan has cleared)
- **Designs:** none. The canvas has no Planner artboard. The screens below are built from
  components that already exist (the What's left card and its committed breakdown, the debt plan's
  group rows) and use only tokens (`design/README.md`).

## Purpose
*"I need a simulator/playground. It's autopopulated with bills and income, allows me to
add/edit/remove bills and income, which allows me to better plan future months and money moves."*
(owner, #54)

A **scenario** starts as the household's real plan. You change it freely: a new job in March, a
bill that starts next month, an extra $200 a month on the car loan. You then pick **one month**, this
month or up to 24 months ahead, and see that month's What's left, what is committed and what comes
in, **real beside scenario**, with the bills, income and envelopes that changed marked. Nothing you
do in a scenario touches the real budget. When one change turns out to be right, you can apply that
change to the real plan, one at a time, confirming each.

The planner looks at **one month at a time**. It does not draw a 12- or 24-month series, and it
does not give debt-free dates or interest saved: those stay on `/debt-plan`, which has its own
what-if (`GET /api/debt-plan/projection`). A debt extra in a scenario shows only as what it does to
the chosen month's money.
## User stories
- As a member, I want to open a planner that already has my real bills, income, envelopes and
  debts in it, so I don't type my budget a second time.
- As a member, I want to add, edit or remove a bill or income source in a scenario without the real
  budget changing.
- As a member, I want to pick a month and see What's left and committed for it, scenario beside
  real, with the differences marked.
- As a member paying off debt, I want to try a bigger monthly extra and see what it does to a
  month's What's left.
- As a member, I want to keep a few named scenarios ("Pay the car off early", "New job in March"),
  rename them, and duplicate one to try a variant.
- As a member, I want to apply one change from a scenario to my real plan, see what it will change
  first, and confirm it.
- As a viewer, I want to see the household's scenarios and their comparisons, knowing I can't
  change anything.
## Decisions (owner, #54)
Final. The model options below were weighed before these; the choices are recorded in ADR-0061.

- **A scenario is shared with the household.** Every member reads every scenario. A `VIEWER` reads
  and never writes.
- **A scenario follows the real plan.** It stores only its changes, an overlay applied in memory at
  read time. An untouched scenario equals the real plan at every moment.
- **One month at a time.** The comparison takes a `month` (`YYYY-MM`), this month or up to 24
  months ahead, and defaults to next month. No series, no per-debt debt-free dates, no interest
  saved.
- **Future What's left follows the payoff plan** (#84, ADR-0081). A month after a debt's payoff
  month leaves the debt and its bill out, on each side by that side's own plan, because the real
  summary does. The comparison's `note` says so in the months where it happens. (Until #84 a future
  month counted every debt unpaid today.)
- **Dated bill changes** (#85, 0.7.0): "rent goes up in March" and "the gym stops in June" came to
  bills first (ADR-0056, and a bill's end date), and the planner uses the real rules. See
  [Dated bill changes](#dated-bill-changes-85).
- **Limits:** 10 scenarios per household, 100 changes per scenario, 30 comparison reads a minute
  per person.
## The model: what a scenario is

### Requirements the model is judged on

1. **No maths drift.** The issue requires that the real services run against scenario data, so
   there is no second copy of the arithmetic.
2. **An unedited scenario equals the real plan exactly**, to the cent and to the month, and a test
   pins it.
3. **Isolation.** Scenario data never reaches What's left, the check-in, Home, reports or imports.
4. **Upgrade safety** (CLAUDE.md #11). Later migrations must not quietly change what a saved
   scenario means.
5. **The cost of changing the services** so they can take a plan held in memory as input.

### The seam both real options need

The read services load their own inputs by household and compute from them in the same method:
`BillService.list` loads `Bill` entities and occurrence rows, `IncomeService.list` loads sources,
terms and receipts, `EnvelopeService.allocatedFor` asks SQL for a `SUM`,
`GoalService.setAsideFor` builds `GoalLedger`s from repositories, `DebtService.figuresFor` and
`PayoffPlanService.plan` read `DebtBalanceService.factsFor`, whose `DebtFacts` carries a `Debt`
entity. `PeriodSummaryService.summarise(actorId, period)` composes them.

So the real services can't be pointed at other data as they stand, whichever storage is chosen.
Every option that keeps one copy of the maths needs the same refactor: **split each read into
*load* and *compute*.**

- `PlanInputs` is an immutable record of everything the plan figures read, loaded once per request
  for the caller's household. It holds bills, recorded occurrences for the months asked for, income
  sources with terms and receipts, envelopes and repeating series for those months, goals as
  `GoalLedger`s (already a pure record), debts as value records (not the `Debt` entity) with their
  facts, the payoff plan (strategy, extra, custom order), the base currency and *today*
  (ADR-0053).
- Each service gets a pure function over it, such as `BillsForPeriod billsFor(PlanInputs,
  YearMonth)`, `MonthTerm envelopesFor(PlanInputs, YearMonth)`, `PlanView planFor(PlanInputs)`, and
  `PeriodSummary summarise(PlanInputs, YearMonth)`.
- **The live endpoints run that same function**: `summarise(actorId, period)` becomes
  `summarise(load(household), period)`. Every existing integration test then exercises the
  function the planner will use, and the refactor is proved by those tests staying green
  **unchanged**.
- **Inputs are records, never JPA entities.** If a scenario edit were applied to a managed `Bill`,
  Hibernate's dirty checking could flush it into the real row. A read-only transaction sets manual
  flush today, but isolation must not depend on a flush mode. Records make that write impossible.
- `EnvelopeService.allocatedFor` moves its `SUM` into Java over the loaded rows. Its result must
  equal the SQL figure, which `PeriodSummaryIT` and the envelope ITs already pin.

The existing pure parts carry over unchanged: `common.schedule.Projection`, `Bill.datesIn`,
`PayoffLadder` (no clock, no database), `InterestSaved`, `GoalLedger.monthContribution`.

### Option A: a full copy into scenario tables

Creating a scenario copies bills, income sources and terms, envelope series, goals and their plan
steps, debts and the payoff plan into `scenario_bills`, `scenario_income_sources` and so on. Edits
write to the copies. Reads load `PlanInputs` from the copies instead of the live tables.

- **Drift:** the compute is shared through the seam, but **loading** is not. Each copy table needs
  its own loader that maps rows into the same records, which is a second mapping of every column.
  When a later migration adds a column that changes the maths, the live loader reads it. The copy
  table doesn't have it, so the scenario computes with a default, and it does so silently.
- **Unedited equals real:** true only at the moment of copying. Once a paycheck is received or a
  bill marked paid, an untouched scenario differs from the real plan for reasons nobody chose. The
  identity test can pin the instant of copying and nothing after it. Copying recorded facts too
  (receipts, occurrences, debt payments) makes this worse: the copy then holds a frozen financial
  history.
- **Isolation:** strong. The tables are separate.
- **Upgrade safety:** weak. Every future migration that touches a plan table must also change, and
  backfill, its scenario twin. Forgetting to is not caught by any existing test.
- **Service change:** the seam, plus a second loader per entity type.

### Option B: an overlay of changes over live data (recommended)

A scenario stores **only its changes**: *add* this bill, *edit* these fields of that income
source, *remove* this envelope series. Each read loads the live `PlanInputs`, applies the
scenario's changes to the records in memory, in order, and runs the same compute functions. The
real column and the scenario column of a comparison come from **one** load in **one** request.

- **Drift:** none. There is one loader and one compute. An overlay changes values, never maths.
- **Unedited equals real:** true **by construction, at every moment**. An empty overlay is the
  identity function, and the test can pin it on any data, at any time.
- **Isolation:** structural. Scenario rows are read only by the planner package. The only code that
  turns a change into a different `PlanInputs` is `ScenarioOverlay.apply`, and only the planner
  calls it (an ArchUnit rule). Live readers call `load(household)`, which takes no overlay. See
  [Isolation](#isolation).
- **Upgrade safety:** strong. A change's payload is stored in the shape of the public **request**
  DTO for that edit (`NewBill`, the bill `PATCH`, and so on). The API only grows (CLAUDE.md #11),
  so a payload saved by 0.6.0 still parses in every later release. A field added to the model later
  isn't in old payloads, so the scenario inherits the live value. That is the right answer, and no
  migration has to know scenarios exist.
- **Service change:** the seam only, plus `ScenarioOverlay` (the planner's own code).
- **The cost:** a change can outlive its target. If a scenario edits Rent and Rent is later deleted
  or edited in the real plan, the change is marked and handled ([Stale changes](#stale-changes)).
  A copy would instead have been wrong without saying so.

### Option C, rejected: a shadow household

Copy the plan into the live tables under a hidden second `household_id` and run the services
unchanged. This needs no refactor, which is why it will be proposed again. It is rejected because
the data would sit in the real tables, so isolation would rest on every query, the admin console,
backups and counts remembering to exclude it. It goes against ADR-0026's one household per instance.
Debt balances come from payments and a card's balance from its ledger, so financial history would
have to be copied. It has Option A's staleness as well.

### Option D, rejected: compute on the client

Run the plan arithmetic in TypeScript and Dart over data the client already has. That is two more
copies of the maths, which is the drift the issue forbids.

### Recommendation

**Option B, on the load/compute seam.** It is the only option where "unedited equals real" is true
at every moment, not only at the moment of copying. Its isolation comes from code structure. Its
upgrade safety comes from a rule the API already follows. The refactor it needs is needed by
Option A as well. The owner agreed it, and it is recorded
as ADR-0061.

## Rules and behaviour

### What a scenario can change
A scenario can express **only what the real plan can express**, through the real model's own
fields and operations. That is what makes the maths the same and apply-back exact.

| Target | Add | Edit (any of) | Remove means |
|---|---|---|---|
| Bill | a name, an amount, a schedule, a start date, an end date (#85) | name, amount **from a date** (ADR-0056, #85), schedule, start date, end date (#85) | **retire** (`active: false`): no projected occurrences; rows already recorded still count, as live. If the bill pays a debt, **the debt's minimum goes too, in the scenario only** ([below](#removing-a-bill-that-pays-a-debt-135)) |
| Income source | a name, a fixed amount, a schedule, a start date | name, schedule, amount **from a date** (ADR-0044) | **retire with a last pay date** |
| Envelope (one month) | a name and an amount in a month | amount | delete that month's envelope |
| Debt plan (one per household) | n/a | the extra on top of the minimums | n/a |

Built: those four. **Not built:** repeating envelopes (series), goal plan steps, and changes to a
debt itself (its minimum, APR, extra per month, a new or archived debt). They need an input record
the overlay can replace (a `DebtFacts` is derived from payments and terms) and are listed under
[Out of scope](#out-of-scope).

#### Changing a goal's monthly amount (#136)

A scenario `EDIT` of a `GOAL` carries `{fromPeriod: "YYYY-MM", monthlyAmount}` (the goals API's own
month format, as `PUT /api/goals/{id}/contribution-plan/{fromPeriod}` takes it). It is the plan write
as a change: the goal's plan in the scenario is the live plan with `GoalLedger.stepsWith(fromPeriod,
amount)` applied, the one place a plan change is defined, so *"from that month on the plan is this
amount, replacing later steps"* is the live rule and not a copy of it. What the goal contributes to a
month is then the ledger's own `monthContribution` (a goal that began the month reached still counts
zero, a recorded top-up still counts in full), so the scenario's `goalsSetAside` and `left` follow.

- **Months before `fromPeriod` do not move; months from it do**, until a later real step (replaced by
  this one). `0` is a pause: the line carries `pausedFrom` (the month) when the pause is at or before
  the month shown, and the client says *"Paused from {month}."* When the change starts **after** the
  month shown, the line looks unchanged, so the client works that out from the scenario's `changes`
  list (no new server field) and says *"Pauses from {month}."* (amount `0`) or *"Changes to {amount}
  from {month}."*; the change dialog's title names the goal (*"Change {name}'s monthly amount"*).
- **Only an `EDIT`.** `ADD` and `REMOVE` of a `GOAL` are `400 validation-failed` naming `kind`, as the
  debt plan's are. One change per goal (`409 scenario-change-exists`). `targetVersion` is the goal's
  `version`.
- **Validation:** `fromPeriod` and `monthlyAmount` are both required. Every date and month in any
  change payload must fall in years 1900–9999 (`CalendarRange`), so `+10000-01` is a `400` at the
  edge, not a stored change no client can read back (security review, 0.6.9). The amount is a string with the
  goals' own pattern (`^\d{1,15}(\.\d{1,4})?$`, not negative) and at most the goal currency's decimal
  places (`GoalService.planAmount`, the check `setPlan` makes). A write to an **archived** goal is
  `409 goal-archived`; one in **another currency** than the household's is `400` naming `targetId`
  (such goals are not in the month's set-aside). A past `fromPeriod` is **not** refused when the
  change is made (the scenario reads it as the real model reads such a step) and is
  `422 goal-plan-period-past` on apply.
- **Stale:** an archived, deleted or other-currency goal is `TARGET_GONE`; a goal whose `version`
  moved (its plan or fields changed live) is `TARGET_CHANGED` and still applies.
- **The planner moves no money** (CLAUDE.md #13): a plan figure, said on screen ("A plan only. No
  money moves into or out of a goal."). Apply writes the plan step (`GoalService.setPlan`) and no
  contribution, transaction or transfer.

#### Removing a bill that pays a debt (#135)

The planner answers *"how much would I have left if that debt were gone?"* by removing the bill that
pays it. By the live rule a retired bill moves its debt's minimum into `debtMinimumsNotInBills`, so
`left` does not move; a scenario has no other way to say "this debt is gone", so the overlay does:

- A scenario `REMOVE` of a `BILL` that is linked (`debts.bill_id`, as of the live data) to a debt still
  in the plan also puts that debt in `DebtInputs.goneDebts`. The debt's **minimum and share** are left
  out of the month's debt term, **in every month the planner computes**, whether or not the bill is
  due that month. `committed` falls and `left` rises by the bill's amount for the month; `debtPayments`
  loses the debt's line.
- **A debt is linked to at most one bill, and a bill to at most one debt** (`ux_debts_bill_id`), so
  there is no "paid by two bills" case: removing the bill is the only way to drop the debt.
- **Unchanged:** the debt plan's extra (`debtPlanExtra`, and the extra the plan reads from every
  debt), the debt's balance, and the real column. A removed bill whose debt is paid off, archived or
  absent is an ordinary removal. Only the scenario's inputs change; no live rule or endpoint does.
- **The planner moves no money** (CLAUDE.md #13): this is a planning figure, and the line says so.
- **Line and change.** The removed bill's line, and the change in `changes`, carry `debtRemoved:
  {debtId, debtName}` (null otherwise). The client shows `planner.line.debtGoesToo` on the line.
- **Apply back is unchanged:** it retires the bill and nothing else. The real budget still counts the
  debt's minimum, so the confirmation (built from the change's `debtRemoved`) shows
  `planner.apply.debtStays`: pay the debt off or archive it there. A real `left` does not move.

- **Recorded facts are never scenario data.** A scenario can't mark a bill paid, receive a
  paycheck, log a debt payment or contribution, or add a transaction. Those are things that
  happened, and they come through from the live data in every scenario. This month's paid rent
  counts at what was paid, as on the Budget page.
- **A scenario amount for a bill applies from a date** by the real bill's rule ([Dated bill
  changes](#dated-bill-changes-85)). A change saved before 0.7.0 has no date, and keeps meaning
  what it meant: one figure for every date, replacing the bill's dated history.
- **Moving a bill to a card changes no figure.** What's left counts a bill once whatever account
  pays it (`bills-and-income.md`), so paying a bill from another account is not a scenario change.
- **One change per target.** A scenario holds at most one change per item: a second change to the
  same item is `409 scenario-change-exists` naming the first, which is replaced with `PATCH`.
- **Fields left alone follow the real plan.** An edit stores only the fields it set. If the real
  Rent's category changes later, the scenario's Rent follows it.
- **Changes apply in the order they were made** (`seq`). Items added by the scenario get
  server-generated UUIDs when the change is made.
- **Validation is the live endpoint's rules.** A payload is the planner's own closed record per kind
  of change (below), with the same amount pattern, the same schedule coherence check
  (`ScheduleRequest.toRecurrence`) and Bean Validation. Unknown fields are refused, and an amount
  that is a JSON number is refused: money is a string (ADR-0006).
- **Not checked in a scenario:** the live maxima (200 bills, 200 income sources). A scenario holds
  at most 100 changes, which bounds the work per comparison.
### Stale changes

Each edit or remove records the target's live `version` when it was made. When a scenario is
read, each change has a `status`:

| Status | When | Effect |
|---|---|---|
| `APPLIES` | the target is there, unchanged since | applied |
| `TARGET_CHANGED` | the target's live `version` moved since | **still applied**: the scenario's values win for the fields it set, and the list says *"Rent changed in your real plan since you made this. The scenario still uses $1,450.00."* with **Use the real value** (delete the change) |
| `TARGET_GONE` | the target was deleted live, or a referenced id (category, account, linked bill) no longer resolves in the household | skipped, listed with the reason, and offered **Remove** |
| `UNREADABLE` | the payload no longer binds (only after a **rollback** to an older release, whose DTOs reject newer fields) | skipped, listed as *"Made by a newer version of Nightjar Budget"*, never a `500` |

### The comparison
`GET /api/scenarios/{id}/comparison?month=2027-03` computes, from **one** `load(household)`:

- **The month.** `month` is this month (the household's today, ADR-0053) or up to 24 months ahead.
  It defaults to **next month**: the current month is mixed with what has already been paid, and the
  point of the planner is the months to come. Outside that range is `400 validation-failed`, field
  `month`.
- **Figures.** For the month, **real** and **scenario** `PeriodSummary` from the same
  `summarise(PlanInputs)`, reduced to `income`, `committed`, `left` and the four committed parts
  (`billsExcludingDebts`, `envelopesAllocated`, `debtPayments`, `goalsSetAside`). `difference` is
  scenario less real, computed on the server: the client never subtracts money. With no changes the
  scenario column is still computed, from inputs the overlay rebuilt, so the identity is a fact about
  the compute and not a shortcut.
- **Lines.** The month's bills, income sources, envelopes and **goals** (#136: each unarchived goal in
  the base currency with its set-aside for the month, zero included), each with its amount on each side
  (`real`, `scenario`; null where the item is not on that side) and a `mark`: `ADDED`, `EDITED`,
  `REMOVED`, or `STALE` (a change whose target is gone or whose payload no longer reads, shown with
  the name it had). The debt plan's extra is a line of its own (`debtPlanExtra`). A debt extra is
  shown only as what it does to the month's money.
- **Changes.** Every change with its `status` ([Stale changes](#stale-changes)), and `debtRemoved` on
  the removal of a bill that pays a debt (#135).
- **Note.** When a debt the payoff plan clears before the month is left out of it, on either side,
  `note` is `{code: "paid-off-debts-left-out", message}` (#84). The client words it (ADR-0023).
  Otherwise null. (`future-month-counts-todays-debts`, sent before #84, is no longer sent.)
- **The planner never calls `EnvelopeService.fill`.** The live summary endpoint writes repeating
  envelope copies into the month it reads (ADR-0051). The planner reads months ahead and must write
  nothing. The envelope compute counts the repeats the month has not been given, as the live
  figure does, without the write. An architecture rule and `PlannerIsolationIT` hold this.

**Future months follow the payoff plan, as the real plan does** (#84, ADR-0081). The summary reads
each debt's payoff month from the ladder `/debt-plan` draws, projected from the side's own inputs:
from the month after it, the debt asks for no minimum and its bill stops, and what it paid rolls on
in the plan's extra while another debt takes it. A scenario with a bigger extra therefore drops a
debt sooner than the real column does. There is no planner-only rule: `ComparisonService` projects
each side once and passes it to the same `summarise` and `bills` the Budget page runs.
### The next 12 months (#86)
`GET /api/scenarios/{id}/months` is the next 12 months from next month, real beside scenario, so a
change that pays off a debt in March and frees money from April can be read as a run, not one month
at a time.

- **Each month is its own comparison.** `ComparisonService.run` reads the scenario once and, for each
  month, loads, overlays and summarises it with the same code `compare` runs. A month in the run
  therefore never disagrees with the same month picked on its own (`DebtPayoffMonthsIT` checks all
  twelve, figure by figure, against `/comparison`).
- **Shape:** `{currency, months: [{month, real, scenario, difference}], realDebtFree,
  scenarioDebtFree}`. Each side is the comparison's `Figures`; `difference` is scenario less real,
  worked out on the server. `realDebtFree` and `scenarioDebtFree` are `YYYY-MM`, when that side's
  payoff plan clears its last base-currency debt, the same month `/debt-plan` gives; null when one
  never clears or there is no debt.
- **Fixed length, no parameters.** 12 months from next month, within the 24-month horizon. It counts
  as one read against the 30-a-minute limit (see Security, Accepted risks).
- **What it shows.** What's left on each side and the difference, as a line chart and a row a month,
  and the two debt-free months when both sides have one. Committed is not repeated: with income
  unchanged it moves by exactly what What's left does, and the one-month view has every part of it.
  Interest saved is not shown: the debt plan's own what-if already says it.
- **Older clients** don't call it and are unaffected. A phone that shows it needs a server with it;
  the server upgrades first.

### Apply one change back

- **One change at a time, each confirmed.** No endpoint applies more than one change, and there is
  no *apply all*.
- **Apply-back is a call to the real write.** Each kind maps to the public service method the live
  endpoint calls, with the caller's own identity: `GoalService.setPlan` (a goal change, #136; the
  goal's own `goal-plan-period-past` / `goal-archived` refusals come back as they are), `BillDebts.create` / `update` (the web's own path for a bill; `update(active: false)` retires),
  `IncomeService.create` / `update` (terms with their `effectiveFrom`, or retire with the end
  date), `EnvelopeService.create` / `update` / `delete`, and `PayoffPlanService.update`. So authorization, validation, locks, limits and every
  `409` are the live ones. There is no new way of writing into live tables.
- **The confirmation shows exactly what will be written**, real value → new value per field, from
  the scenario's change list, e.g. *"Change Rent in your real budget: $1,400.00 → $1,450.00 a
  month. Apply?"*. Removing says which real operation it is: *"Retire Gym in your real budget. Its
  paid months are kept."*
- **A stale view is refused.** The request carries the live `version` the confirmation showed. A
  different live version is `409 stale-version` and nothing is written. The client re-reads and
  asks again. An add carries no version.
- **The change is consumed.** In the same database transaction as the live write, the change is
  deleted from the scenario, because the real plan now carries it. The scenario's own column is
  unchanged. The real column moves to meet it. A retried request finds no change and gets `404`, so
  a timeout can't apply a change twice. The scenario row is locked (`FOR UPDATE`) first, so two
  taps are serialised.
- **No change refers to another** in the built kinds (a payload names no id), so there is no
  `scenario-change-depends` and no id rewriting.
- The version is required for an edit or a removal (`400` field `targetVersion` when absent) and
  ignored for an add. A change whose target is gone or whose payload no longer reads is `422
  scenario-change-not-applicable`.
- Only an `APPLIES` or `TARGET_CHANGED` change can be applied. A `TARGET_CHANGED` change's
  confirmation shows the **current** real value on the left.

### Limits
| Limit | Value | Refusal |
|---|---|---|
| Scenarios per household | 10 | `409 scenario-limit-reached` |
| Changes per scenario | 100 | `409 scenario-change-limit-reached` |
| Payload size per change | 8,192 UTF-8 bytes (measured as bytes in the service, as `octet_length(payload::text)` does in the database) | `400 validation-failed`, field `payload` |
| Name | 1–80 characters, trimmed, unique per household ignoring case | `400` / `409 scenario-name-taken` |
| Comparison month | this month to 24 months ahead; default next month | `400 validation-failed`, field `month` |
| Reads that load the plan | 30 per caller per minute, shared by the list, one scenario, the comparison and the 12-month run | `429` with `Retry-After` |
| Months in a run | 12, from next month, fixed (#86) | no parameter to refuse |

The household's counts are taken under a lock on the household row, as repeating envelopes are, so
two racing requests can't pass 10 or 100. The rate limit is `ComparisonRateLimiter`, the
`TermsSolveRateLimiter` pattern: a fixed window, in memory, per authenticated user id.
### Isolation

- Scenario tables are read and written only through `planner.persistence`, and that package is used
  only by `planner.service` (ArchUnit).
- `ScenarioOverlay` is package-private to `planner.service`, and an architecture rule
  (`PlannerArchitectureTest`) allows only `PeriodSummaryService` and the overlay to construct a
  `PlanInputs`, and only `planner.service` to call the inputs' `with` methods. The overlay builds new
  records and never changes the ones it was given.
- Home, the check-in, reports, imports, the Budget page and `/debt-plan` keep calling their live
  methods, which call `load(household)` with no overlay. No live endpoint takes a scenario id.
- The only write the planner makes to live tables is apply-back, through the live services.

## Data model
Migration: `V55__scenarios.sql`. Two new tables. No existing table or
row changes, and nothing is backfilled.

- `scenarios`: `id uuid`, `household_id` (FK, `ON DELETE CASCADE`), `name varchar(80)`,
  `created_by uuid` (FK users, `ON DELETE SET NULL`), `created_at`, `updated_at`, `version bigint`.
  `UNIQUE (household_id, lower(name))`, `UNIQUE (id, household_id)`, a `CHECK` that the name is
  trimmed and 1 to 80 characters.
- `scenario_changes`: `id uuid`, `household_id`, `scenario_id` (composite FK
  `(scenario_id, household_id)` to `scenarios`, `ON DELETE CASCADE`), `seq int`, `kind`
  (`ADD | EDIT | REMOVE`), `target_type` (`BILL | INCOME | ENVELOPE | DEBT_PLAN`, and `GOAL` from `V67`, #136), `target_id uuid`
  (null for `DEBT_PLAN`; for `ADD`, the id given to the added item), `target_version bigint` (the
  live version when an edit or removal was made), `target_name varchar(120)` (what the item was
  called then, so a change whose target is gone can still say what it was about), `payload jsonb NOT
  NULL`, `created_at`, `updated_at`.
  - `CHECK (jsonb_typeof(payload) = 'object')`, `CHECK (octet_length(payload::text) <= 8192)`, the
    V19 `import_mappings` pattern.
  - `UNIQUE (scenario_id, seq)`. A partial unique index on `(scenario_id, target_type, target_id)`
    for one change per item, and one on `(scenario_id)` where `target_type = 'DEBT_PLAN'`.
  - `CHECK`s that `DEBT_PLAN` has no `target_id` and every other type has one, and that an edit or
    removal of an item has a `target_version`.
- **No foreign key from `target_id` to the target**, on purpose. A deleted target must leave the
  change in place, marked `TARGET_GONE`, not silently cascade the household's edit away.
  Ownership is checked when the change is written (the target must resolve in the caller's
  household) and again on every read (the overlay looks ids up only in this household's inputs, so
  another household's id matches nothing).
- **Money in payloads is a JSON string**, as on the wire (ADR-0006). The payload mapper refuses a
  JSON number where an amount belongs, refuses unknown fields, and reads decimals as `BigDecimal`.

**Upgrade:** an existing install gets two empty tables and an empty Planner. No figure on any
existing screen changes. The load/compute split ships first and changes no response, which is shown
by the existing suite passing unchanged; `PlannerUpgradeIT` then upgrades demo-shaped data across
`V55` and pins the budget to figures recorded before the planner existed.
## API
All under `/api/scenarios`. Session or bearer, CSRF on the session. The household always comes from
the caller's membership. Something that is not the household's is `404`. Collections are paginated
(`page`, `size`) like the rest of the API; at most 10 scenarios exist.

| Method | Path | Purpose | Auth |
|---|---|---|---|
| `GET` | `/api/scenarios` | List (rate-limited): `id`, `name`, `createdBy`, `changeCount`, `needsLookCount`, `updatedAt`, `version` | any member |
| `POST` | `/api/scenarios` | `{name, copyOf?}` -> `201`. Empty means "the real plan". `copyOf` duplicates another scenario's changes | `OWNER`, `MEMBER` |
| `PATCH` | `/api/scenarios/{id}` | `{name, version}` rename | `OWNER`, `MEMBER` |
| `DELETE` | `/api/scenarios/{id}` | delete it and its changes. Nothing live is touched. `204` | `OWNER`, `MEMBER` |
| `GET` | `/api/scenarios/{id}` | (rate-limited) the scenario and its changes. Each change has `kind`, `targetType`, `targetId`, `targetName`, `status`, `payload` | any member |
| `POST` | `/api/scenarios/{id}/changes` | `{kind, targetType, targetId?, payload}` -> `201`. A second change to one item is `409 scenario-change-exists` with `params.changeId` | `OWNER`, `MEMBER` |
| `PATCH` | `/api/scenarios/{id}/changes/{changeId}` | `{payload}` replace the payload; re-made against the real item as it is now | `OWNER`, `MEMBER` |
| `DELETE` | `/api/scenarios/{id}/changes/{changeId}` | undo that change in the scenario. `204` | `OWNER`, `MEMBER` |
| `GET` | `/api/scenarios/{id}/comparison?month=` | one month, real beside scenario ([The comparison](#the-comparison)). Rate-limited | any member |
| `GET` | `/api/scenarios/{id}/months` | the next 12 months, real beside scenario ([The next 12 months](#the-next-12-months-86)). Rate-limited | any member |
| `POST` | `/api/scenarios/{id}/changes/{changeId}/apply` | `{targetVersion?, today?}` -> `200` `{kind, targetType, targetId, scenario}` | `OWNER`, `MEMBER` |

- **The payload of a change**, by `targetType` and `kind` (all amounts are strings, schedules are
  the bill and income endpoints' `schedule` object):

  | Target | `ADD` | `EDIT` (at least one) | `REMOVE` |
  |---|---|---|---|
  | `BILL` | `{name, expectedAmount, schedule, startDate?, endDate?}` | `{name?, expectedAmount?, effectiveFrom?, schedule?, startDate?, endDate?}` (a date goes with an amount, #85) | `{}` (retire) |
  | `INCOME` | `{name, amount, schedule, startDate?}` | `{name?, amount?, effectiveFrom?, schedule?}` (a date goes with an amount) | `{endDate}` (retire) |
  | `ENVELOPE` | `{name, month, amount}` | `{amount}` (that envelope's month) | `{}` (delete) |
  | `DEBT_PLAN` | not offered | `{extraAmount}` (no `targetId`) | not offered |
  | `GOAL` (#136) | not offered | `{fromPeriod: "YYYY-MM", monthlyAmount}` (both required) | not offered |

- **`debtRemoved`** (#135, optional, `{debtId, debtName}` or `null`) is on a comparison bill `Line`,
  and on a change in `GET /api/scenarios/{id}` and in the comparison's `changes`: the removal of a
  bill that pays a debt. The apply confirmation is built from the change, so there is no separate
  preview. It only adds a field; an older client ignores it and shows the new figures without the
  new wording.
- **`needsLook` (#91)**, additive: a boolean on every comparison line and on `debtPlanExtra`, true
  when the line's change is `TARGET_CHANGED` or `TARGET_GONE`. An older client ignores it.
- **Goals (#136)**, all optional and additive: the comparison has `goals`, a list of lines shaped
  as the others (`id`, `name`, `real`, `scenario`, `mark`, `debtRemoved`) plus `pausedFrom` (a month,
  or null), and `targetType` may now be `GOAL`. An older client ignores `goals`; **an older phone
  cannot read a scenario holding a `GOAL` change** (its parser refuses an unknown `targetType`), so
  it shows that scenario's error. The server upgrades first, so update the phone.
- Amounts are strings everywhere. Months are `YearMonth` strings (`"2027-03"`).
- `today` on apply is the client's date, through `HouseholdDay`, as on every live write that dates
  something by today.
- Refusals: the live ones on apply, and `409 scenario-limit-reached`, `scenario-change-limit-reached`,
  `scenario-name-taken`, `scenario-change-exists`, `stale-version`, `422
  scenario-change-not-applicable` (applying a `TARGET_GONE` or `UNREADABLE` change), `400
  validation-failed` naming `payload`, `kind`, `targetId`, `targetVersion` or `month`, and `429`.
- **Not built:** `GET /api/scenarios/{id}/items` (the scenario's items in the live list DTOs) and
  `?against=<scenarioId>` on the comparison. Neither was in the owner's cut.
- The API is new. An older phone doesn't know it exists and is unaffected. The server upgrades
  first: a phone build that shows the Planner needs these endpoints.
## UI

Both clients ship in 0.6.0, together. CLAUDE.md says web and phone never drift, and nothing here
needs a capability the phone lacks. Every figure is computed on the server, so the phone needs no
maths. Both viewports, light and dark.

> **Superseded in 0.9.0 by [Redesign (A)](#redesign-a-090)**, which says what each control below
> became and where it now lives. Kept for the rules it records (wording, VIEWER, online-only).

### Web: `/planner`
- **Nav entry "Planner"** after Budget. The page opens with one line: *"Try changes to your plan
  without touching your real budget."*
- **The list**: each scenario's name, who made it, *"3 changes · 1 needs a look"* (the stale count),
  and **New scenario** (name, then created), **Duplicate**. Rename and Delete are in a row menu, and
  Delete is confirmed with *"Your real budget isn't affected."* Empty state: *"No scenarios yet. A
  new one starts as your real plan."*
- **A scenario** (`/planner/{id}`), two columns from 1024 px and stacked below:
  - **Changes** (left): the scenario's changes, each with its kind, its target's name and its
    status, and an **Edit / Undo change** menu. Adding or editing opens the **same dialog** the real
    page uses (the shared schedule editor, the income terms dialog with *from when*), with a banner:
    *"Scenario: your real budget won't change."*
  - **One month** (right): a **month picker** (this month to 24 months ahead, next month first).
    Below it, What's left and Committed as **Real**, **Scenario** and **Difference** columns for
    the one month, with the four committed parts. A non-zero difference is shown with a sign and
    words (*"+$120.00 more left"*), never by colour alone. A negative What's left uses
    `--negative` (`--color-accent-text` before 0.9.0), as on Budget. Under it the month's bills, income and envelopes, one row
    per item with its real and scenario amount and a chip *Added*, *Changed*, *Removed* or *Needs a
    look*. The `note` is one line under the figures.
  - Each change has **Apply to my budget...**, which opens the confirmation in [Apply one change
    back](#apply-one-change-back). On success: *"Applied. Rent is now $1,500.00 in your budget."*
- A `VIEWER` sees the list, every scenario, every figure and every change, and gets no New, Edit,
  Remove, Rename, Delete or Apply control.
### Phone: More → Planner
- Same list, same create, duplicate, rename and delete.
- A scenario had two segments, **Changes** and **Month**, until 0.9.0 (now one page, see below).
  - *Changes* is the change list with chips. Adding and editing open the real sheets with the
    scenario banner, and each change has **Apply to my budget...**.
  - *Month* has the month picker, then one card: What's left real -> scenario with the difference in
    words, committed the same, a tap expands the four parts, then the item rows with chips.
- **Online only for writes**, as every phone write is (`mobile-app.md`, decision 3). Editing,
  creating and applying say *"Needs a connection"* rather than queueing. A queued apply-back would
  confirm against a view that may be stale. The last comparison read is cached (encrypted, as all
  cached data) and shown read-only with its age.
### Wording

The screen says **Scenario** and **your real budget** (the screen name for the plan is Budget).
It never says "simulation", "sandbox" or "copy". It also never says a scenario is a copy, because
it isn't one. It follows the real plan until you change something.

## Security considerations

Touches `../architecture/security-model.md` on household scoping, roles, CSRF, input validation and
rate limiting. The data is the household's whole plan plus the household's hypotheses about its
future (a job change, a debt), which is as sensitive as anything in the instance.

### Assets

The scenarios and their changes. The live plan, which apply-back writes. The instance's CPU, which
the comparison spends.

### Entry points

The eleven endpoints above. Only `POST .../apply` writes to live tables. The 12-month run (#86)
takes no parameter but the scenario id.

### Attacks considered

1. **Another household's ids in a path, a target or a payload** (a bill, income source or
   envelope id as an edit's or removal's target; a payload names no other id). The scenario and change resolve through the caller's household (`404`
   otherwise). On write, `targetId` and every id inside the payload must resolve in the caller's
   household, or in this scenario's own adds, else `404`, as the live endpoint would. On read, the
   overlay looks up only in this household's `PlanInputs`, so even a row that got past the write
   check matches nothing and is `TARGET_GONE`. ADR-0026 means there's one household per instance,
   but the check is the household boundary, as everywhere (ADR-0017).
2. **A `VIEWER` writing.** Every write, apply included, calls `requireWriteAccess` before looking
   up any id, and gets `403`. That covers both transports. Apply-back then goes through the live
   service, which checks write access **again**. A `VIEWER` gets no personal scenarios: creating
   one would be a `VIEWER` writing household data, and the read-only role means never writes. The
   other option, a private read-only copy per viewer, was rejected for that reason.
3. **Apply-back as a write path.**
   - It is not a new write path. It calls the live service methods, so validation, limits, locks
     and `409`s can't diverge from the live endpoints.
   - It writes one change per request and has no bulk form.
   - It carries the live `version`, so it can't apply over a view the person didn't see
     (`409 stale-version`).
   - It consumes the change in the same transaction, under a scenario row lock, so a replay or a
     double tap can't write twice. A replay gets `404`.
   - Its payload was validated by the live DTO when it was stored, and it is **bound and validated
     again** at apply time. A payload in the database is not trusted because it was valid once.
4. **Scenario data reaching live figures.** Structural ([Isolation](#isolation)). Inputs are
   records, not entities, so dirty checking can't flush a scenario value into a live row.
   `IsolationIT` proves it (below).
5. **Mass assignment.** A payload binds to a request DTO, never an entity, with
   `FAIL_ON_UNKNOWN_PROPERTIES`. `kind` and `targetType` are closed enums. `household_id`,
   `created_by` and `seq` never come from the request.
6. **DoS through horizons, counts and loops.**
   - A comparison is **one month** (this month to 24 months ahead), so it is one load and two
     summary computes. There is no series and no debt-ladder projection in it.
   - 10 scenarios and 100 changes cap stored data and the work per computation. 8 KB caps each
     payload, in the database as well as the service.
   - **The 12-month run (#86)** is twelve of those loads and computes, and two projections of the
     debt plan (ADR-0081), one a side: the projection reads the debts and the plan, not the month. It has no parameter: the length is fixed on the server,
     so a request can't ask for 600 months. It counts as one read against the same limit (see
     Accepted risks).
   - The list, one scenario and a comparison each load the household's plan, so they share one
     limit per caller (30/minute) on the `TermsSolveRateLimiter` pattern: a
     fixed window, in memory, keyed by the authenticated user id, accepted for one household on one
     box (ADR-0026).
7. **Floats.** Amounts are strings in payloads, `BigDecimal`/`Money` in compute, `NUMERIC(19,4)`
   in every live table apply-back writes. Differences are computed on the server. No client
   subtracts money.
8. **Disclosure in logs.** No scenario name, item name, amount or payload is logged at any level.
   Log lines carry ids, `kind` and `targetType`. `PlannerDisclosureIT` checks `INFO` and `DEBUG`.
9. **Unreadable payloads after a rollback** are `UNREADABLE` and skipped, never a `500` carrying a
   Jackson message.

### Controls, and where each is enforced

| Control | Where |
|---|---|
| Household scoping | `PlannerService` via membership; composite FKs on `(id, household_id)` |
| `VIEWER` refused | `requireWriteAccess` in `PlannerService`, then again in the live service on apply |
| Payload validity | the planner's own closed records + Bean Validation + the live amount and schedule rules, on write, on read and on apply; jsonb `CHECK`s |
| Limits | `PlannerService` under the household lock; `CHECK`s on size |
| Isolation | package structure + ArchUnit (`PlannerArchitectureTest`); input records; `PlannerIsolationIT` |
| Rate limit | `ComparisonRateLimiter` (per caller, fixed window) |

### Accepted risks

- Who applied a change isn't recorded on the live row. This is the same gap bills and transfers
  already have (`bills-and-income.md`, Known gaps).
- The rate limiter is per instance, in memory, as `TermsSolveRateLimiter` already accepts.
- The 12-month run counts as **one** read though it does twelve months' work, so one member can
  make about 360 month loads a minute. Each is bounded (one household's rows, at most 100
  changes), the caller must be a signed-in member of the one household on the box (ADR-0026), and
  charging it twelve would leave two edits a minute, since both clients read it after each edit.
  Accepted for that reason (#86).
- The run is not an attack on another household: it resolves the scenario through the caller's
  membership, as the comparison does, and an id that isn't the household's is `404`. Its
  response carries only the month figures the comparison already returns, so it discloses
  nothing new; spoofing, tampering and repudiation don't apply to a read with no write.

## Edge cases

- **No bills, income, debts or goals:** the comparison renders zeros. The debt card says *"No debts
  in your plan"*, as `/debt-plan` does.
- **The month turns over** between two reads: the default month and the allowed range move with
  it, and a month that has become past is refused. Changes
  are not dated by the month they were made, except where the real model dates them (income terms
  `effectiveFrom`, goal steps `fromPeriod`, envelope series months). A step dated in a month that
  is now past follows the live rule for past dates (`goal-plan-period-past` etc.) **only on
  apply**. In the scenario it reads as the real model reads such a step.
- **An edit made before the real plan changed the same field:** the scenario's value wins, and the
  change is `TARGET_CHANGED`.
- **Removing a debt linked to a bill:** archive's live semantics apply. The bill's amount moves
  between the bills and debt payments lines exactly as on the Budget page.
- **A card that takes its balance from its ledger** (`balance_from_account`): its balance is live
  and can't be edited in a scenario. Its terms can be edited only where the debt form allows.
- **Debts in another currency:** the month figures are base currency, as the summary is (ADR-0022,
  ADR-0039).
- **A scenario whose every change is stale:** it equals the real plan, and the list says *"Nothing
  in this scenario applies any more."*
- **Deleting a scenario** never touches live data. Deleting the household cascades it. Deleting
  the member who made it leaves it with no *Made by*.
- **Two members editing one scenario:** each change is its own row. A rename carries `version`.
  Editing the same target at once is serialised by the unique index, and the second gets
  `409 scenario-change-exists`.
- **Applying an add whose name is now taken live** (`bill-name-taken`): the live `409` is returned
  and the change stays.
- **Negative What's left** is shown negative, never clamped, on both sides.

## Out of scope

- **Removing a real bill's end date in a scenario** ("what if the gym doesn't stop?"). A change
  can set or move an end date; an absent field follows the real bill, so there is no way to say
  "none" yet. Removing it on the real bill is one Edit.
- **Editing recorded facts**: payments, receipts, contributions, transactions, transfers, account
  balances. A scenario is a plan, not a ledger.
- **Applying many changes at once.** The issue rules it out, and it would be a bulk overwrite with
  one confirmation.
- **Per-member private scenarios** (owner question 1), **exporting or sharing a scenario**, and
  **day-by-day cash flow**. The figures are monthly, as the plan is.
- **Replacing `/debt-plan`'s own what-if** (`GET /api/debt-plan/projection`). It stays: it's the
  one-number preview on that page, and the planner is the whole-plan version.
- **Writing repeating-envelope copies** for planned months (see `fill` above).
- **A series of months, debt-free dates and interest saved** (owner's scope change, #54). One month at
  a time. Those stay on `/debt-plan`.
- **Repeating envelopes, a goal's other fields (target, account, name, adding, archiving or deleting
  one), and changes to a debt itself** (its minimum, APR, extra per month, a new or archived debt) in a
  scenario. A goal's monthly amount is built (#136). The overlay replaces input records, and a debt's
  figures are derived (`DebtFacts`) from payments and dated terms; replacing them is its own piece
  of work. A debt's extra is expressed through the debt plan's extra.
- **Comparing two scenarios** (`against`) and the `/items` endpoint.
## Questions for the owner (answered)
All five were answered on the issue (#54). The answers are under [Decisions](#decisions-owner-54).

1. **Shared or private?** Shared with the household. A `VIEWER` reads and never writes.
2. **Future What's left and cleared debts.** Kept today's rule for #54; #84 then changed the real
   rule (ADR-0081) and the planner follows it.
3. **Bills that change or stop on a date.** Out of scope for #54; built in #85 (0.7.0), bills first.
4. **Follow the real plan or freeze it?** Follow it: a scenario stores only its changes.
5. **Limits and horizon.** 10 scenarios, 100 changes, 30 comparison reads a minute. The horizon
   became one chosen month, this month to 24 ahead.
## Build plan
Each slice ships on its own with its tests. `security-auditor` reviews slices 2 and 3.

1. **Backend: the load/compute seam.** Done. No migration and no visible change.
2. **Backend: scenarios, changes, overlay, one-month comparison.** Done (`V55`).
3. **Backend: apply-back.** Done.
4. **Web.** Done (see [As built (web, #54)](#as-built-web-54)): `/planner` list, scenario page with a
   month picker, change dialogs, comparison, apply confirmation; `tools/ui-check.sh` at both
   viewports, light and dark; the `VIEWER` view.
5. **Phone.** Done (see [As built (phone, #54)](#as-built-phone-54)): More -> Planner, Changes and
   Month segments, online-only writes, the cached read-only comparison, widget tests and goldens.
6. **User guide.** Not written: from the running UI (ADR-0012), with a demo scenario added to
   `tools/ui/fixtures/demo-data.ts`.
## Testing notes
- **`ScenarioIdentityIT`**: the pin the issue asks for. An empty scenario's real and scenario
  columns equal `GET /api/periods/{p}/summary` to the cent in seven months from this month to 24
  ahead, with two debts and a bill-linked debt in the plan. A scenario whose changes are all
  `TARGET_GONE` equals it too. Adding a change and undoing it restores the identity. The scenario
  column is always computed, never shortcut.
- **`PlannerIsolationIT`**: every live read (summary for five months, `/debt-plan`, debts, bills,
  income, envelopes, goals, net worth, the check-in, a report) is byte-equal before and after a
  scenario holding every kind of change is read, changed, duplicated and deleted. A separate test
  hashes every table of the real plan, with a repeating envelope present, so a planner read that
  wrote a repeat copy (the envelope fill) fails it.
- **`PlannerArchitectureTest`**: only `planner.service` uses `planner.persistence`; nothing outside
  the planner depends on it; the planner never calls `EnvelopeService.fill` or `periods`; only
  `PeriodSummaryService` and `ScenarioOverlay` build a `PlanInputs`; only `planner.service` changes
  a plan input.
- **`ScenarioDifferenceIT`**, figures checked by hand on the demo plan: a new income source; a raise
  from a month (the months before are unchanged); a new bill; a bill that starts next month (nothing
  this month); a removed bill; an edited bill; an envelope edit (its own month only); a new envelope;
  the debt plan's extra (committed, off What's left); a bill that changed in the real plan since is
  still applied and says so; the `note`; the default month.
- **`ApplyBackIT`**, one case per kind: the real result equals the live endpoint's for the same
  payload; the change is gone and the scenario's own column is unchanged; a wrong `targetVersion` is
  `409` and writes nothing; a missing one is `400`; a replay is `404`; two concurrent applies write
  once; a gone target is `422`; a real refusal comes back as it is and the change stays; a `VIEWER`
  gets `403` under both transports; CSRF is required on the session.
- **`PlannerAuthorizationIT`**: `401` on every route; a `VIEWER` reads and never writes, session and
  bearer; a member writes with either transport; CSRF; ids that belong to nothing, or to another
  kind of item, give `404`; malformed requests give `400`, including an unknown field and an amount
  that is a JSON number. There is no second household to plant a row in (ADR-0026,
  `uq_households_singleton`), so another household's id is tested as an id that belongs to nothing.
- **`PlannerLimitsIT`**: the 11th scenario, the 101st change, an 8 KB payload (service and
  database), the month range, the 31st comparison in a minute (`429`, `Retry-After`) and that the
  limit is per person, unique names, stale rename.
- **`ChangePayloadsTest`**: the strict mapper (unknown field, number for an amount, negative,
  over-precise, empty edit, incoherent schedule) and that a stored payload that no longer binds reads
  as unreadable and never throws.
- **`PlannerUpgradeIT`**: demo-shaped data migrated to `V52`, upgraded across `V55` on a fixed
  clock: the budget equals figures recorded before the planner, the new tables are empty, what
  existed is untouched, and an empty scenario on that data equals the real budget.
- **Not yet**: `PlannerDisclosureIT` (no name, amount or payload in logs at `INFO` and `DEBUG`); the
  logging was written to carry ids, kinds and types only. **Clients**: covered by the web specs and
  the phone's tests (see the As built notes).

## As built

Backend slices 1 to 3 (the load/compute seam, scenarios with the one-month comparison, apply-back).
Migration `V55__scenarios.sql`, ADR-0061.

**The seam.** Each read service is split into a load that returns an immutable input record and a
compute over it, and the live endpoints are load then compute:

| Term | Load | Compute |
|---|---|---|
| Bills | `BillService.inputsFor` -> `BillInputs` (`BillRow`, `BillTermRow` values) | `BillPlan.forPeriod` |
| Income | `IncomeService.inputsFor` -> `IncomeInputs` (`IncomeSourceRow`, `IncomeTermRow`) | `IncomePlan.forPeriod` |
| Envelopes | `EnvelopeService.inputsFor` -> `EnvelopeInputs` | `EnvelopePlan.allocated` / `term` (the `SUM` moved into Java) |
| Goals | `GoalService.inputsFor` -> `GoalInputs` (`GoalLedger` was already a record) | `GoalPlan.setAside` |
| Debts | `DebtService.inputsFor` -> `DebtInputs` | `DebtService.figuresFor(DebtInputs, ...)`, `PayoffPlanService.extraFor(plan, ...)` |
| Month | `PeriodSummaryService.load` -> `PlanInputs` | `PeriodSummaryService.summarise(PlanInputs)` |

The existing suite passes unchanged, which is the proof that no response moved. Where the doc said
"records, never entities": the bills, bill terms, income sources and terms are values, which is what
the overlay replaces. Facts the overlay never changes (recorded occurrences, received paychecks,
categories, accounts, each debt's `DebtFacts` with its `Debt`) are read-only references. The debt
plan's overlay is a value (`PlanRow`): the overlay builds, holds and mutates no entity, which an
architecture rule checks. The apply response's scenario is read after the write commits, in a
read-only transaction of its own. Isolation rests on those rules and on `PlannerIsolationIT`.

**Where this differs from the plan above.**

- The payload of a change is the planner's own closed record per kind (the table in [API](#api)), not
  the live request DTO. The live DTOs bind "mentioned" flags through setters, which is awkward to
  store and to read back strictly; the planner's records keep the live amount pattern and the live
  schedule check and refuse unknown fields.
- **Targets built:** bills, income sources, one month's envelope, and the debt plan's extra. Not built:
  repeating envelopes, goal plan steps, changes to a debt itself ([Out of scope](#out-of-scope)).
- **Not built:** `/items`, `?against=`, `scenario-change-depends` (no payload names another change's
  item), the id rewriting that went with it, the live-maximum check on a scenario's adds (100 changes
  bound it), and the real value beside the scenario's value per field in a change (a client has the
  payload and the live item).
- A scenario amount for a bill replaces the bill's dated history with one figure when the change has
  no `effectiveFrom` (every change made before 0.7.0); with one, it applies from that date by the
  real rule ([Dated bill changes](#dated-bill-changes-85)).
- An income edit with an amount takes effect from `effectiveFrom`, or from today, replacing terms from
  that date on: the live write's own rule.
- An added envelope counts only in the month it names, and an edited or removed one only in its own
  month. A repeat the added envelope's name replaces stops counting, as the live query does.
- A scenario's `createdBy` is the member's id, not a name.
- Editing a bill that is also a debt's minimum changes the bills and debt payments lines through the
  bill, as it does live, but does not re-derive the debt's own minimum.
- `SeamIdentityIT` (24 months of every live response byte-equal across the refactor) was not written;
  the existing suite, `PlannerUpgradeIT` and `ScenarioIdentityIT` carry that claim.
- The mobile fixtures for the planner's responses are generated by `MobilePlannerFixtureIT`
  (`mobile/test/fixtures/planner.generated.json`), ahead of the phone screens.

**Decisions made where the spec was open.** The default month is next month. A second change to one
item is a `409` naming the first, and `PATCH` replaces it. The target's name is stored with the change
so a stale one can say what it was. A `PATCH` re-makes the change against the real item as it is now,
so it stops reading as stale. Apply needs the real item's version for an edit or removal and nothing
for an add. The comparison always runs the summary compute twice, even for an empty scenario.

## As built (web, #54)

`/planner` (the list) and `/planner/:id` (a scenario), lazy, in `frontend/src/app/features/planner/`.
**Planner** is in the main menu after Budget (the menu is flat, and the debt plan, goals and the other
secondary pages are reached the same way). Strings are `planner.*` in `en.json`.

- **The list.** Name, *Changes: n* and *Needs a look: n*, and per row **Duplicate**, **Rename** and
  **Delete** (confirmed, *"Your real budget isn't affected."*). **New scenario** asks for a name and
  opens it. Both stop at 10 with one line saying so; the server's `409`s are said from their codes.
  *Made by* is not shown: the API returns the member's id, not a name (see As built above).
- **A scenario.** Two columns from 1024 px, stacked below. *Changes* on the left, one month on the
  right. The month picker lists this month and the 24 after it and opens on next month.
- **Figures.** Real, Scenario and Difference for Income, Committed (with its four parts) and What's
  left. The difference is the server's and is said as *"+$525.00 more left"* or *"-$50.00 less"*, with
  a tinted ground and an edge bar as well, so colour is never the only signal. A negative What's left
  uses `--negative` (`--color-accent-text` before 0.9.0). The browser adds and subtracts no money.
- **Lines.** Bills, income, the month's envelopes and the debt plan's extra, each with its real and
  scenario amount and a word: *Added*, *Changed*, *Removed*, *Needs a look* (the `STALE` mark). A line
  whose change no longer applies as written (*TARGET_CHANGED* or *TARGET_GONE*) says *Needs a look*,
  the Changes list's word, not *Changed* (#91): the line's `needsLook` says so. A removed
  line offers **Put back**. The `note` is one line under the figures, worded from its code
  (`planner.note.<code>`); an unknown code shows nothing.
- **Changes.**
  - **Reused:** the shared schedule editor (`app-schedule-fields`) and its form helpers. The real bill
    and income dialogs are **not** reused: they carry a category, a paying account, a pay link, a debt
    and hourly pay, none of which a scenario can express, so showing them would promise what is not
    kept. The planner has one small dialog for add, change and retire.
  - **Sends only what differs.** An edit starts from the real item (read through the real services)
    and sends the fields that differ from it, so the rest keeps following the real plan. If nothing
    differs the dialog says *"Change something first."* An income amount goes with a *from when* date.
    Retiring income asks for the last pay date; removing a bill or an envelope is one tap, undone with
    **Undo** or **Put back**.
  - **One change per item.** Editing an item that already has a change replaces it (`PATCH`). Switching
    between an edit and a removal removes the earlier change first, then adds the new one (two calls,
    not atomic; a failure between them leaves the item unchanged in the scenario).
  - **Validation** comes from the server's problem details, by code, in the dialog.
  - **Limits.** At 100 changes the add, edit and remove controls are disabled and a line says so.
- **Apply to my budget...** reads the real item first and shows each field it will write, real value
  then new (*"Change Rent in your real budget."*). Confirming sends `{targetVersion, today}`. A `409
  stale-version` re-reads the item and asks again (*"Your real budget changed. Check the new values."*).
  A `422` (target gone) says so and disables Apply. A `404` (already applied) closes with a note. On
  success: *"Applied. Rent is now $1,500.00 in your budget."* and the change leaves the list.
- **Rate limit.** A `429` on a month read keeps the last figures on screen, says when to try
  again, and offers **Try again**.
- **A viewer** gets the list, every figure and every change, and no control that writes.
- **Not in the web slice.** Repeating envelopes, goal steps and changes to a debt itself (the API does
  not offer them).

**Tests.** Vitest: `planner-data.spec.ts` (payload builders, month range, request shapes),
`planner.page.spec.ts`, `scenario.page.spec.ts` (viewer, 429, edit, apply, stale, gone, undo).
`tools/ui/specs/app/planner.spec.ts` with the mock in `tools/ui/fixtures/planner.ts` (option
`planner: 'demo' | 'empty'`, off by default so the user-guide captures never see it) covers every state
above in both viewports and both themes.

## As built (phone, #54)

More -> **Planner** (`/more/planner`, first of the entries after Check-in: Budget is a tab on the phone,
so "after Budget" lands here) and `/more/planner/:id`, in `mobile/lib/features/planner/`. Every string
is a web `planner.*` key; the only phone-only text is the committed-parts toggle
(`planner.phone.parts`, `planner.phone.partsHide`).

- **The list.** Name, *Changes: n*, a *Needs a look: n* tag, and a row menu with **Duplicate**,
  **Rename** and **Delete** (confirmed, *"Your real budget isn't affected."*). **New scenario** asks for a
  name and opens it. At 10 the button is off with the web's sentence; a server refusal (name taken, the
  limit) is said from its code and the dialog stays open.
- **A scenario** has two segments. *Changes* reads the scenario only (one read): each change in words
  (`planner.kind.<KIND>.<TYPE>`), its amount, a status line for a moved or gone target or a payload a
  newer app made, and **Edit**, **Undo change** (*Use real value* / *Remove* for a stale one) and
  **Apply to my budget...**. *Month* has the picker (this month and 24 ahead, opening on next month),
  then one card, then the lines. A scenario's rename is the pencil beside its title.
- **The card.** Income, Committed and What's left, each stacked as **Real**, **Scenario** and
  **Difference** (three columns do not fit at large text). The difference is the server's and is said as
  *"+$355.00 more left"* with a tinted ground and an edge bar. The edge is the second accent where more is
  good (income, What's left) and the first where it is not (committed), so colour is never the only
  signal. Committed expands to its four parts, and to *Spent past envelopes* and *Spent outside your
  plan* when the server sends `overPlan` and `notInPlan` (ADR-0064, #108) — absent from an older
  server, where the card shows the four it always did. A negative What's left uses the accent text
  colour. The `note` is one line under the card, worded from its code; an unknown code shows nothing.
- **Lines.** Bills, income, the month's envelopes and the debt plan's extra, each with *Real* and
  *Scenario* and the word *Added*, *Changed*, *Removed* or *Needs a look*. **Edit**, **Remove** (income
  asks for its last pay date), **Undo** and **Put back**. At 100 changes add, edit and remove are off and
  say why; undo stays on.
- **The change sheet** is one sheet for add, change and retire (the real bill and income sheets are not
  reused, as on the web). It reuses the schedule editor. An edit starts from the real item (read through
  `GET /api/bills|income|envelopes/{id}` and `GET /api/debt-plan`) with the change's own values over it,
  and **sends only the fields that differ from the real item**; an income edit keeps its *from when*. If
  nothing differs it says *"Change something first."* Amounts are the strings typed and are never parsed
  to a `double`.
- **Apply** opens a sheet that reads the real item now and shows each field real then new, and sends
  `{targetVersion, today}` (an add sends `today` only). `409 stale-version` re-reads the item and asks
  again; a `404` on the read or a `422` says it is gone and turns Apply off; a `404` on the apply closes
  with *"That change was already applied or removed."* Success says *"Applied. Salary is now $3,600.00 in
  your budget."*
- **Online only for writes.** Every write is refused with the offline note when the last request did not
  reach the server, and nothing is queued. The Planner reads are cached like every other screen's, so the
  last comparison read stays on screen with its age.
- **Rate limit.** A `429` on a read keeps the figures on screen, says *"Too many attempts. Wait 45
  seconds and try again."* from `Retry-After`, and offers **Try again**. The shared stale banner is not
  used for it, because it would say the server did not answer.
- **A viewer** sees the list, every change and every figure, and is offered no control that writes. A
  forced write is the API's translated `403`.
- **Not built on the phone**, as on the web: repeating envelopes, goal steps and changes to a debt itself.
  A scenario's *Made by* is not shown (the API returns an id, not a name).

**Fixtures.** `planner.generated.json` was regenerated by `MobilePlannerFixtureIT` with what a phone
actually asks: `/api/auth/me`, the accounts and Home's reads in every state (the first recording had none, so
no screen could open against it), the apply requests with the `today` the phone sends, the real items an
edit and an apply read, and rename, duplicate, delete, a change's replacement and removal and a taken name.
Written by hand in `test/features/planner/planner_hand.dart` (the exception the fixture server already makes
for other routes): the removal of a bill, retiring income, an envelope and the debt plan's extra (bodies the
recording never sent), the apply of an add, and the refusals only a reached state gives (`422`, `404`,
`429`). The fixture server reserves `GET /api/income/{id}` for a hand route and answers `404` unless one is
set, so the planner tests hand back the recorded body (`useRecordedIncome`).

**Tests.** `planner_requests_test.dart` (the month range, the payload builders, apply bodies, money as
strings, the recorded answers read), `planner_screens_test.dart` (list, statuses, month, note, 429),
`planner_writes_test.dart` (every write against its recorded exchange, the apply refusals, viewer, offline,
the 100-change limit). Sabotage proof: dropping `targetVersion` from the apply body fails three apply tests
(restored). Goldens in `test/goldens/planner_golden_test.dart`, light and dark for the list, the scenario's
changes, the month's card and lines, the change sheet (edit, add, retire) and the apply confirm (plain,
add, stale); the list, changes and month also mirrored and at text 2.0.

**The server upgrades first.** A phone build that shows Planner needs `/api/scenarios`; an older server
answers it `404`, which the screen shows as its translated error.

## Removing a bill that pays a debt (#135)

Server: `ScenarioOverlay` (`DebtRef`, `goneDebts`), `DebtInputs.goneDebts` read by `DebtService.figures`.
Web: the removed line shows `planner.line.debtGoesToo`; the apply dialog shows `planner.apply.debtStays`.
Phone: the same in `comparison_lines.dart` and `apply_sheet.dart`. Test: `ScenarioDebtBillRemovalIT`.
The server upgrades first; a phone a release behind just shows the new figures.

## Goal changes (#136)

Migration `V67__scenario_goal_changes.sql` re-creates the `target_type` CHECK with `GOAL` added; every
existing row keeps its meaning (`ScenarioGoalChangeUpgradeIT` upgrades a V66 database holding one
change of each old kind). Server: `GoalInputs.GoalRow` now carries the goal's `version`;
`GoalPlan.shares` (one share per counted goal, the ledger's `monthContribution`); `ScenarioOverlay.GoalState`
(`stepsWith`); `ChangePayloads.GoalEdit`; `LiveWrites` (`GoalService.setPlan`); `Comparison.goals` /
`Line.pausedFrom`. Web: the Goals lines, the dialog's month and amount (`planner.goals.*`,
`planner.dialog.goal*`), the apply confirmation reading the plan step in force at `fromPeriod`
(`RealItemsService`). Phone: the same in `comparison_lines.dart`, `change_sheet.dart`,
`apply_sheet.dart`, `change_list.dart`; a change of a `targetType` a build does not know is left out
of its list instead of failing the screen. Tests: `ScenarioGoalChangeIT`, `ScenarioGoalChangeUpgradeIT`,
`PlannerIsolationIT` (a goal change and each goal's plan steps byte-equal before apply),
`planner_goals_test.dart` and the `*-goal*` goldens. The one-month figures say a goal's line is a
plan: **no account moves** (CLAUDE.md #13).

## The next 12 months on screen (#86)

- **Web:** a *Next 12 months* card on the scenario page: a fitted line chart of What's left (scenario
  solid, real dashed, each with its sentence as the chart's text alternative), the debt-free sentence
  (*"Debt-free in August 2027. Without these changes, December 2027."*) when both sides have one, and
  a table a row a month with Real, Scenario and the difference in words. It shares the one-month
  table's styles. It is read on arrival and again after every change, but not when only the picked
  month changes. A failed read keeps the last run on screen with the error and *Try again*.
- **Phone:** the same card under the change list on *Changes* (a third segment broke *Changes* in
  two at large text), with a block a month built from the month card's own figure block.
- Both state nothing moves money: the scenario banner and the page's lede already say the real budget
  doesn't change, and nothing in the run writes.

## A less crowded scenario page (#91)

- **One word.** A line whose change needs a look says *Needs a look*, as its change does; *Changed*
  is kept for a change that still applies. Chosen over a second sentence on the line: one word, and
  the reason is already in the Changes list. The server says it, as `needsLook` on each line and on
  `debtPlanExtra` (its `mark` stays `EDITED`, so the line stays editable); web and phone read it. A
  phone a release behind ignores it and says *Changed*, as before.
- **The month first.** The web scenario page is one column: *One month* (its picker on the heading's
  row), then *Next 12 months*, then *Changes*. At 1280 by 720 the month's figures are on the first
  screen; before, two columns put the change list first and cut the figures off. Rename sits beside
  the title. The phone keeps its *Changes* and *Month* segments: nothing was cut off there.
- **Planner is easy to find.** The web nav is the phone's tabs plus *More* (`dashboard.md`, Web).

## Dated bill changes (#85)

A scenario changes a bill the way the real bill changes (ADR-0056 and "A bill ends on a date" in
`bills-and-income.md`), with **no planner-only copy of the maths**:

- **An amount from a date.** `EDIT` of a `BILL` takes `effectiveFrom` beside `expectedAmount`. The
  overlay applies `BillTermRow.changedFrom`, the value form of the live write's rule: the rows that
  start on or after the date go (`BillTermRow.replacedBy`, which `BillTermsHistoryService.change`
  asks too), one row from the date takes their place carrying the figures in force then, and a
  change to the figures already in force changes nothing. Months before the date keep their amount,
  a real change scheduled before it still applies, and each occurrence then reads the row on its
  due date through the same `BillPlan` the Budget page runs. `effectiveFrom` without an amount is
  `400 validation-failed` naming `payload`.
- **An end date.** `ADD` and `EDIT` of a `BILL` take `endDate`. The overlaid `BillRow` carries it,
  and `Bill.datesIn` projects nothing after it, as for a real bill. An end before the payload's own
  start date is a `400`. A one-time bill takes none (the clients never send one).
- **Apply** writes what the bill form would: the dated row through `BillChanges.effectiveFrom`, the
  end date through `BillChanges.endDate` (`LiveWrites`), so the real column meets the scenario's.
  The confirmation lists **Amount from** and **Ends on** (real end beside the new one).
- **Clients.** Web and phone ask **Amount applies from** on a bill edit (today by default, sent
  only with a changed amount) and **Ends on (optional)** on a repeating bill's add or edit (sent
  only when it differs from the real bill's). The change list says *"From 1 Mar 2027"* and *"Ends
  30 Jun 2027"* under the change, so a month before it that looks unchanged reads as it should.
- **Replacing a dated change keeps its dates.** `PATCH .../changes/{id}` on a bill change whose
  stored payload has `effectiveFrom` or `endDate` keeps them when the new payload leaves them out,
  as the real bill's `PATCH` keeps `endDate`: a phone that predates them replaces the whole payload
  without them and must not drop a date it cannot see. Only an explicit `null` clears one.
  `effectiveFrom` is kept only beside an amount. The web and the phone send that `null` when a date
  the change had is emptied on the form (`clearingDates`), and an edit's form starts from the
  change's own date. `ScenarioDatedBillChangeIT` pins an older phone's whole-form replacement.
- **A debt the bill pays.** Ending, in a scenario, a bill that pays a debt counts the debt's minimum
  on its own from the month after, by the summary's rule, so `left` does not rise; the real debt plan
  does the same after a real end date (`debt-plan.md`, "When the bill ends").
- **Upgrade.** A change saved before 0.7.0 has neither field and keeps its meaning: an amount with
  no date is still one figure for every date (`BillEndDateUpgradeIT`). The payload grows only, so a
  build that predates it reads such a change (its parser takes the two names already, for income)
  and applies it through the server.
- **Moves no money** (CLAUDE.md #13): a planning figure, as every planner line is.
- Tests: `ScenarioDatedBillChangeIT` (from-a-date, a real change before it kept, an end freeing the
  amount from the month after, an added bill ending, refusals, apply writing the dated row and the
  end date, a viewer refused), `BillTermRowTest`, `ChangePayloadsTest`, the web's
  `planner-data.spec.ts` and the phone's `planner_requests_test.dart`.

## One-time items (#104)

A scenario `ADD` change on a bill or income source carries a full `schedule`, so it may be
`ONE_TIME` (its date in `anchorDate`): the way to try a bonus or a one-off bill in one month. It
projects in that month only and applies as a real one-time item. No new change type. See
`bills-and-income.md`, "One-time income and bills (#104)".

## Every few months (#210)

The same `schedule` may be `EVERY_N_MONTHS` with `everyMonths` and its first due date in
`anchorDate`: a scenario's Add a bill or Add income offers **Every few months** like the real forms,
with no start date. It projects in its own months only. See `bills-and-income.md`, "Every few
months".

## Redesign (A), 0.9.0

Issue #180, ADR-0085. Phase 5 of `../plans/redesign-a.md` (0.9.x), the third tab of the **Plans**
place, labelled *What if…*. Mockup: `../plans/redesign-a/planner-desktop-light.png`. Tokens from
`design/tokens/warm.css`. **No rule above changes**: a scenario is an overlay (ADR-0061) and
nothing touches the real plan until **Apply to my budget…**.

**Layout.** `h1` *"What if…"*, *"Try changes to your plan without touching your real budget."*,
**New scenario**. Desktop: a scenario list (left, about a third) and the open scenario (right).
Phone: the list, then the scenario as its own page.

**The list** (`GET /api/scenarios`): each row `name`, *"Alex · 2 changes"* (the member named by
`createdBy` from `GET /api/households/current/members`, `changeCount`), and a *1 needs a look* chip
(`--warning-soft`) when `needsLookCount` is above zero. Under the list, an `--info-soft` note:
*"Scenarios never change your real budget."*

**The open scenario** (`GET /api/scenarios/{id}`):

- **Changes**: a row per change: the item's name, a chip *Changed* / *Added* / *Removed*, one line
  *"$1,450.00 → $1,250.00 from October"* or *"$600.00 once, in September"* from the change's fields,
  and **Apply to my budget…** (the existing confirm). **Add a change** under them.
- **A month side by side** (`GET /api/scenarios/{id}/comparison?month=`): the month picker, then
  *Real budget* `real.left` *"still free"*, *This scenario* `scenario.left`, and *Difference* from
  the month's `difference` in `GET /api/scenarios/{id}/months`, *"+$200.00"*. The client subtracts
  nothing.
- **The next 12 months** (`GET /api/scenarios/{id}/months`): two lines, *Real budget* (`--chart-3`,
  dashed) and *This scenario* (`--chart-1`), still free per month; legend as text; `aria-hidden`
  with **Show as a table**. The mockup's sentence *"September dips for the move, then every month is
  $200 better"* is cut: it is prose no field produces.

**States.** No scenarios: *"Nothing to compare yet"*, *"Try a cheaper flat, a new job or an extra
debt payment."*, **New scenario**. `VIEWER`: reads; no New, Add, Apply. **Phone**:
`features/planner` takes the same list and scenario page, same copy. Tests: the difference read from the
server, `needsLookCount` chip, `VIEWER`. User guide: *try-changes-in-the-planner*.

### As built (Redesign (A), both clients)

What shipped, and where it differs from the plan above.

- **Desktop list beside the open scenario.** `/planner` and `/planner/:id` both still work: `:id`
  is a child route of the list page, and one route-scoped `PlannerListStore` feeds both, so a
  rename, duplicate or delete shows in the list at once. From 1024 px the list (a third) stays
  beside the scenario, and `/planner` alone opens the first scenario. Below that, the list is one
  page and the scenario another, with an *All scenarios* link back. The shell draws the Plans tabs.
  The phone keeps More → Planner, then the scenario as its own screen.
- **The list** names the maker from the members read. A failed members read (or a maker who has
  left) shows the count alone: *"2 changes"*. It never hides a scenario.
- **The difference is the comparison's own `difference.left`**, not the run's (the plan above said
  `/months`). It is the same server figure, and it covers every month the picker offers (24, where
  the run covers 12). Its sign is a character and a word: *"+$525.00 more still free"*,
  *"−$45.00 less still free"*.
- **Order: the month first** (#91 still stands), then the next 12 months, then Changes. The mockup
  put Changes first. A scenario opens on the answer, not on the list of edits.
- **A change row**: the item's monogram or keyword icon (`app-avatar` / `PayeeAvatar`), its name,
  a chip *Added* / *Changed* / *Removed* (`app-chip` / `StatusChip`, brand), a *Needs a look* chip
  (warning) when stale, and one line from its own fields. An edit shows the real figure from the
  comparison of the month on screen: *"$1,450.00 → $1,500.00"*. A removal says *"Left out of this
  scenario"*, retired income *"Last pay {date}"*, a paused goal *"Nothing set aside from
  {month}"*. Its controls: **Apply to my budget…** (unchanged confirm and endpoint), **Edit**,
  **Undo change** (or *Use real value* / *Remove* when stale).
- **The month picker stays the select** on both clients. `app-month-switcher` / `MonthPicker` step
  without bounds, and a scenario's months are this month to 24 ahead.
- **The 12-month table is behind *Show as a table*** (`<details>` on the web, a toggle on the
  phone). The chart keeps its own legend and text summary.

**Where the old controls went** (none removed):

| Before | Now |
| --- | --- |
| List row Rename / Duplicate / Delete (web buttons, phone ⋮ menu) | The open scenario: web header buttons beside its name; phone app bar (pencil, then ⋮ for Duplicate and Delete) |
| Duplicate stayed on the list with *Duplicated.* | Opens the copy |
| Delete stayed on the list | Goes back to the list, which says *Deleted.* (web) |
| Phone *Changes* / *Month* segments | One page: month, next 12 months, Changes |
| The month's full figures table and the bills, income, envelopes, goals and debt-plan rows with their Add / Edit / Remove / Undo / Put back | *Every figure for {month}*, under the three tiles; **Add a change** opens it |
| A change's Edit / Undo | On the change row, beside Apply |
| The 12 month-by-month blocks | *Show as a table* under the chart |

**No money moves** except **Apply to my budget…**, the same `POST
/api/scenarios/{id}/changes/{changeId}/apply` with the same body. No endpoint, field or migration
changed; the phone reads `createdBy`, which the server already sent.

**Tests.** Web: `planner.page.spec.ts` (maker named, count fallback, chip, note, empty, `VIEWER`,
error), `scenario.page.spec.ts` (the server's difference shown though the figures say otherwise,
the minus sign, change row line, Add a change, duplicate, delete), `planner-data.spec.ts`
(`changeLine`), `tools/ui/specs/app/planner.spec.ts`. Phone: `planner_screens_test.dart` (the same
cases), `comparison_run_test.dart` (dashed real, solid scenario, table), goldens rebuilt.

