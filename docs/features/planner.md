# Feature: Planner (what-if scenarios)

- **Status:** Planned, not built (#54, target 0.6.0). This is the agent's proposal and has not been
  agreed. It waits on the owner's answers under [Questions for the owner](#questions-for-the-owner).
- **Owner:** Repository owner
- **Last updated:** 2026-12-04
- **Related:** ADR-0032 (occurrences are projected), ADR-0044 (income is effective-dated),
  ADR-0049 (What's left is income less committed), ADR-0051 (repeating envelopes), ADR-0052 (the
  plan's extra is committed), ADR-0036 / ADR-0043 / ADR-0046 / ADR-0047 (the ladder's rules),
  ADR-0053 (today in the instance's time zone), ADR-0006 (money), ADR-0017 / ADR-0026 (household
  scoping), `bills-and-income.md`, `envelopes.md`, `goals.md`, `debt-plan.md`, `money-flow.md`,
  `dashboard.md`, `mobile-app.md`
- **Designs:** none. The canvas has no Planner artboard. The screens below are built from
  components that already exist (the What's left card and its committed breakdown, the debt plan's
  group rows) and use only tokens (`design/README.md`).

## Purpose

*"I need a simulator/playground. It's autopopulated with bills and income, allows me to
add/edit/remove bills and income, which allows me to better plan future months and money moves."*
(owner, #54)

A **scenario** starts as the household's real plan. You change it freely: a new job in March, a
bill that starts next month, an extra $200 a month on the Tesla, Netflix moved to the AMEX. You
then see, month by month for the next 12 or 24 months, what that does to What's left and to what is
committed, and what it does to each debt's and each type's debt-free date and to interest saved. The
scenario is shown beside the real plan with the differences marked. Nothing you do in a scenario
touches the real budget. When one change turns out to be right, you can apply that change to the
real plan, one at a time, confirming each.

## User stories

- As a member, I want to open a planner that already has my real bills, income, envelopes, goals
  and debts in it, so I don't type my budget a second time.
- As a member, I want to add, edit or remove a bill or income source in a scenario without the real
  budget changing.
- As a member, I want to see What's left and committed for each of the next 12–24 months, scenario
  beside real, with the differences marked.
- As a member paying off debt, I want to see how a change moves each debt's debt-free month, each
  type's debt-free month and the interest I save.
- As a member, I want to keep a few named scenarios ("Pay Tesla off early", "New job in March"),
  rename them, and compare them.
- As a member, I want to apply one change from a scenario to my real plan, see what it will change
  first, and confirm it.
- As a viewer, I want to see the household's scenarios and their comparisons, knowing I can't
  change anything.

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
Option A as well. Once the owner agrees, record the choice as an ADR. It has reversal cost and two
real rejected alternatives. Until then it is a proposal and has no ADR.

## Rules and behaviour

### What a scenario can change

A scenario can express **only what the real plan can express**, through the real model's own
fields and operations. That is what makes the maths the same and apply-back exact.

| Target | Add | Edit (any of) | Remove means |
|---|---|---|---|
| Bill | as `POST /api/bills` | name, amount, schedule, `startDate` (#47), `amountVaries`/`tolerance`, category, `paidFromAccountId` (#52) | **retire** (`active: false`): no projected occurrences; rows already recorded still count, as live |
| Income source | as `POST /api/income` | name, schedule, start date, terms **with `effectiveFrom`** (ADR-0044), account | **retire with an end date** |
| Repeating envelope (series) | repeat from a month | amount for "this month and later" from a month | **stop repeating** from a month |
| Envelope (one month) | in a month of the horizon | amount | delete that month's envelope |
| Goal | as `POST /api/goals` | a plan step `(fromPeriod, monthlyAmount)` | **archive** |
| Debt | as `POST /api/debts` (balance as of today) | minimum, APR, `extraPerMonth`, escrow/insurance/fees (#46), linked bill, `noRollOver` | **archive** |
| Debt plan (one per scenario) | — | strategy, `extraAmount`, custom order | — |

- **Recorded facts are never scenario data.** A scenario can't mark a bill paid, receive a
  paycheck, log a debt payment or contribution, or add a transaction. Those are things that
  happened, and they come through from the live data in every scenario. This month's paid rent
  counts at what was paid, as on the Budget page.
- **Moving a bill to a card changes no figure.** What's left counts a bill once whatever account
  pays it (`bills-and-income.md`), so the comparison shows no difference. The scenario's change
  list says so: *"Paying Netflix from AMEX doesn't change What's left. It counts once as a bill
  wherever it's paid from."*
- **One change per target.** Editing a target that already has an edit updates that change, and
  removing it replaces the edit. Removing something the scenario added deletes the add. A scenario
  is a list of at most one change per item, which is what the change list and apply-back show.
- **Fields left alone follow the real plan.** An edit stores only the fields it set. If the real
  Rent's category changes later, the scenario's Rent follows it.
- **Changes apply in the order they were made** (`seq`). An added debt may link to an added bill.
  Items added by the scenario get server-generated UUIDs when the change is created, so later
  changes can refer to them.
- **Validation is the live endpoint's.** A payload is bound to the same request DTO with the same
  Bean Validation, and checked against the same rules (amount strings, schedule parameters, a
  `paysOffDebt` refusal, currency). A request the live endpoint would refuse, the planner refuses
  with the same problem code. The one difference is that ids may name an item this scenario added.
- **Totals stay within the live maxima.** Live plus added minus removed must not pass
  `BillService.MAXIMUM_PER_HOUSEHOLD` (200), income (200), debts (50), goals (50) or repeating
  envelopes (100). Past one, the refusal is the live limit's `409`, with `params.scenario`. These
  maxima are what bound the compute cost, and a scenario must not get around them.
- **Not offered in a scenario:** the bill form's *Create the debt now* shortcut (add the debt, then
  link it), and card terms. Bill end dates and dated bill amounts don't exist in the real model
  (see [Out of scope](#out-of-scope)).

### Stale changes

Each edit or remove records the target's live `version` when it was made. When a scenario is
read, each change has a `status`:

| Status | When | Effect |
|---|---|---|
| `APPLIES` | the target is there, unchanged since | applied |
| `TARGET_CHANGED` | the target's live `version` moved since | **still applied**: the scenario's values win for the fields it set, and the list says *"Rent changed in your real plan since you made this. The scenario still uses $1,450.00."* with **Use the real value** (delete the change) |
| `TARGET_GONE` | the target was deleted live, or a referenced id (category, account, linked bill) no longer resolves in the household | skipped, listed with the reason, and offered **Remove** |
| `UNREADABLE` | the payload no longer binds (only after a **rollback** to an older release, whose DTOs reject newer fields) | skipped, listed as *"Made by a newer version of Budget Owl"*, never a `500` |

### The comparison

`GET /api/scenarios/{id}/comparison?months=12` computes, from **one** `load(household)`:

- **Months.** From this month (the household's today, ADR-0053) for `months` months (1–24,
  default 12). For each month, **real** and **scenario** `PeriodSummary` from the same
  `summarise(PlanInputs, YearMonth)`, reduced to `income`, `committed`, `left` and the four
  committed parts (`billsExcludingDebts`, `envelopesAllocated`, `debtPayments`, `goalsSetAside`).
  Each figure also has a `difference` (scenario − real), computed on the server: the client never
  subtracts money (`goals.md`). Each month's `breakdown` is included for the scenario side only
  when asked (`?breakdown=2027-03`), so the response stays small.
- **Debts.** Real and scenario `PlanView` from the same `planFor(PlanInputs)`, reduced per currency
  group to:
  - the debt-free month;
  - each debt's payoff month;
  - each type group's debt-free month (#48);
  - total plan interest;
  - **interest saved** against each debt at its own minimum (#50), with its `reason` when there is
    none (`rate-unknown`, `baseline-never-clears`) and `excludedNoRate`.

  It also gives the differences: months sooner or later, and interest (real − scenario). Debt dates
  aren't limited by `months`. They come from the ladder and its 600-month cap, as on `/debt-plan`.
  A debt only one side has is listed with the other side `null`.
- **Against.** `?against=real` (default) or `?against=<scenarioId>` compares two scenarios of the
  household. Both sides run through the same function.
- **The planner never calls `EnvelopeService.fill`.** The live summary endpoint writes repeating
  envelope copies into the month it reads (ADR-0051). The planner reads 24 months and must write
  nothing. `allocatedFor` already counts unfilled repeats, so the figure is the same without the
  write.

**Future months count today's debts, as the real plan does.** The live summary's debt term
(`DebtService.figuresFor`) has no month. In March 2027 it counts every debt that is unpaid today,
even one the ladder clears in January. So a scenario that pays the Tesla off early shows an earlier
debt-free month but no rise in What's left after it. The planner shows the real rule, because a
planner-only rule would be the second copy of the maths. The scenario's debt card says it in words:
*"From Aug 2027 the Tesla's $412.00 minimum is free. What's left doesn't count that yet, in your
real plan or here."* See owner question 2.

### Apply one change back

- **One change at a time, each confirmed.** No endpoint applies more than one change, and there is
  no *apply all*.
- **Apply-back is a call to the real write.** Each kind maps to the public service method the live
  endpoint calls, with the caller's own identity: `BillService.create` / `update` / `update(active:
  false)`, `IncomeService.create` / `update` (terms with their `effectiveFrom`, or retire with the
  end date), `EnvelopeService.create` / `repeat` / `update(this month and later)` /
  `stopRepeating`, `GoalService.create` / `setPlan` / `archive`, `DebtService.create` / `update` /
  `archive`, `PayoffPlanService.update`. So authorization, validation, locks, limits and every
  `409` are the live ones. There is no new way of writing into live tables.
- **The confirmation shows exactly what will be written**, real value → new value per field, from
  the scenario's change list, e.g. *"Change Rent in your real budget: $1,400.00 → $1,450.00 a
  month. Apply?"*. Removing says which real operation it is: *"Retire Gym in your real budget. Its
  paid months are kept."*
- **A stale view is refused.** The request carries the live `version` the confirmation showed. A
  different live version is `409 stale-version` and nothing is written. The client re-reads and
  asks again. An add carries no version.
- **The change is consumed.** In the same database transaction as the live write, the change is
  deleted from the scenario, because the real plan now carries it. Any later change in the scenario
  that refers to an item it added is rewritten to the new real id. The scenario's own column is
  unchanged. The real column moves to meet it. A retried request finds no change and gets `404`, so
  a timeout can't apply a change twice. The scenario row is locked (`FOR UPDATE`) first, so two
  taps are serialised.
- **Order is enforced.** A change that refers to an item another change adds is refused
  until that one is applied: `409 scenario-change-depends`, with `params.changeId`.
- Only an `APPLIES` or `TARGET_CHANGED` change can be applied. A `TARGET_CHANGED` change's
  confirmation shows the **current** real value on the left.

### Limits

| Limit | Value | Refusal |
|---|---|---|
| Scenarios per household | 10 | `409 scenario-limit-reached` |
| Changes per scenario | 100 | `409 scenario-change-limit-reached` |
| Payload size per change | 8 KB (`octet_length(payload::text)`) | `400 validation-failed`, field `payload` |
| Name | 1–80 characters, trimmed, unique per household ignoring case | `400` / `409 scenario-name-taken` |
| Comparison horizon | 1–24 months | `400 validation-failed`, field `months` |
| Comparison reads | 30 per caller per minute | `429` with `Retry-After` |

The household's counts are taken under a lock on the household row, as repeating envelopes are, so
two racing requests can't pass 10 or 100.

### Isolation

- Scenario tables are read and written only through `planner.persistence`, and that package is used
  only by `planner.service` (ArchUnit).
- `ScenarioOverlay` is package-private to `planner.service`. No class outside it can build a
  modified `PlanInputs`. `PlanInputs` has no public "with" methods, and the overlay builds a new
  record.
- Home, the check-in, reports, imports, the Budget page and `/debt-plan` keep calling their live
  methods, which call `load(household)` with no overlay. No live endpoint takes a scenario id.
- The only write the planner makes to live tables is apply-back, through the live services.

## Data model

Migration: `V<next free>__scenarios.sql`. Two new tables. No existing table or row changes.

- `scenarios`: `id uuid`, `household_id` (FK, `ON DELETE CASCADE`), `name varchar(80)`,
  `created_by uuid` (FK users, `ON DELETE SET NULL`, shown as *"Made by Sam"*), `created_at`,
  `updated_at`, `version bigint`. `UNIQUE (household_id, lower(name))`,
  `UNIQUE (id, household_id)`.
- `scenario_changes`: `id uuid`, `household_id`, `scenario_id` (composite FK
  `(scenario_id, household_id)` → `scenarios`, `ON DELETE CASCADE`), `seq int`, `kind`
  (`ADD | EDIT | REMOVE`), `target_type` (`BILL | INCOME | ENVELOPE_SERIES | ENVELOPE | GOAL | DEBT
  | DEBT_PLAN`), `target_id uuid` (null for `DEBT_PLAN`; for `ADD`, the id given to the added
  item), `target_version bigint` (live version at the time of an edit or remove), `payload jsonb NOT
  NULL`, `created_at`, `updated_at`.
  - `CHECK (jsonb_typeof(payload) = 'object')`, `CHECK (octet_length(payload::text) <= 8192)`, the
    V19 `import_mappings` pattern.
  - `UNIQUE (scenario_id, seq)`. A partial unique index on `(scenario_id, target_type, target_id)`
    for one change per target, and one on `(scenario_id)` where `target_type = 'DEBT_PLAN'`.
  - `CHECK` that `ADD` has no `target_version` and `EDIT`/`REMOVE` on a live item has one.
- **No foreign key from `target_id` to the target**, on purpose. A deleted target must leave the
  change in place, marked `TARGET_GONE`, not silently cascade the household's edit away.
  Ownership is checked when the change is written (the target must resolve in the caller's
  household) and again on every read (the overlay looks ids up only in this household's
  `PlanInputs`, so another household's id matches nothing).
- **Money in payloads is a JSON string**, as on the wire (ADR-0006), parsed to `BigDecimal`. A JSON
  number in an amount field is refused at binding, as the live API refuses it. The mapper that
  reads payloads back turns on `USE_BIG_DECIMAL_FOR_FLOATS`, which is not set anywhere in the app
  today, so even a stray number is never read through a `double`.

**Upgrade:** an existing install gets two empty tables and an empty Planner. No figure on any
existing screen changes. The load/compute split (slice 1) ships before the migration and changes
no response, which is shown by the existing suite passing unchanged against the demo fixtures.

## API

All under `/api/scenarios`. Session or bearer, CSRF on the session. The household always comes from
the caller's membership. Another household's scenario or change is `404`.

| Method | Path | Purpose | Auth |
|---|---|---|---|
| `GET` | `/api/scenarios` | List: `id`, `name`, `createdByName`, `changeCount`, `staleCount`, `updatedAt`, `version` | any member |
| `POST` | `/api/scenarios` | `{name, copyOf?}` → `201`. Empty means "the real plan". `copyOf` duplicates another scenario's changes | `OWNER`, `MEMBER` |
| `PATCH` | `/api/scenarios/{id}` | `{name, version}` rename | `OWNER`, `MEMBER` |
| `DELETE` | `/api/scenarios/{id}` | delete it and its changes. Nothing live is touched | `OWNER`, `MEMBER` |
| `GET` | `/api/scenarios/{id}` | the scenario and its changes. Each change has `kind`, `targetType`, `targetId`, `targetName`, `status`, and per field `real` → `scenario` values | any member |
| `GET` | `/api/scenarios/{id}/items` | the scenario's bills, income, envelope series, goals, debts and plan settings in the **live list endpoints' response DTOs** (period-less, as a write response is), each marked `ADDED`, `EDITED`, `REMOVED` or null, so the clients reuse their rows | any member |
| `POST` | `/api/scenarios/{id}/changes` | `{kind, targetType, targetId?, payload}` → `201`. A second edit of one target is `409 scenario-change-exists` with `params.changeId` | `OWNER`, `MEMBER` |
| `PATCH` | `/api/scenarios/{id}/changes/{changeId}` | replace the payload | `OWNER`, `MEMBER` |
| `DELETE` | `/api/scenarios/{id}/changes/{changeId}` | undo that change in the scenario | `OWNER`, `MEMBER` |
| `GET` | `/api/scenarios/{id}/comparison?months=&against=&breakdown=` | the side-by-side ([The comparison](#the-comparison)). Rate-limited | any member |
| `POST` | `/api/scenarios/{id}/changes/{changeId}/apply` | `{targetVersion?, today?}` → `200` `{applied: <the live endpoint's response>, scenario}` | `OWNER`, `MEMBER` |

- Amounts are strings everywhere, with their currency. Months are `YearMonth` strings (`"2027-03"`).
- `today` on apply is the client's date, through `HouseholdDay`, as on every live write that dates
  something by today.
- Refusals: the live ones on apply and on change payloads, and `409 scenario-limit-reached`,
  `scenario-change-limit-reached`, `scenario-name-taken`, `scenario-change-exists`,
  `scenario-change-depends`, `stale-version`, and `422 scenario-change-not-applicable` (applying a
  `TARGET_GONE` or `UNREADABLE` change).
- The API is new. An older phone doesn't know it exists and is unaffected.

## UI

Both clients ship in 0.6.0, together. CLAUDE.md says web and phone never drift, and nothing here
needs a capability the phone lacks. Every figure is computed on the server, so the phone needs no
maths. Both viewports, light and dark.

### Web: `/planner`

- **Nav entry "Planner"** after Budget. The page opens with one line: *"Try changes to your plan
  without touching your real budget."*
- **The list**: each scenario's name, who made it, *"3 changes · 1 needs a look"* (the stale count),
  and **New scenario** (name, then created). Rename and Delete are in a row menu, and Delete is
  confirmed with *"Your real budget isn't affected."* Empty state: *"No scenarios yet. A new one
  starts as a copy of your real plan."*
- **A scenario** (`/planner/{id}`), two columns from 1024 px and stacked below:
  - **Plan** (left): the scenario's Bills, Income, Envelopes, Goals, Debts and Debt plan, as
    compact versions of their real rows. Each item has a chip, *Added*, *Changed* or *Removed*,
    and an **Edit / Remove / Undo change** menu. Editing opens the **same dialog** the real page
    uses (the shared schedule editor, the income terms dialog with *from when*, the debt form), with
    a banner: *"Scenario: your real budget won't change."*
  - **Comparison** (right): a month table. Rows are months. For What's left and Committed, columns
    are **Real**, **Scenario** and **Difference**. A non-zero difference is shown with a sign and
    words (*"+$120.00 more left"*), never by colour alone. A negative What's left uses
    `--color-accent-text`, as on Budget. A row expands to the four committed parts. **12 months /
    24 months** toggle. **Compare with** chooses *Real plan* or another scenario.
  - **Debt card** under the table, per currency: debt-free month real → scenario (*"Mar 2031 → Aug
    2029 · 19 months sooner"*), each type group's line, interest saved real → scenario and the
    difference, and per debt its payoff month on each side. The sentence about freed minimums (see
    [The comparison](#the-comparison)) is here.
  - **Changes**: the list of changes with real → scenario values and status. Each has **Apply to
    my budget…**, which opens the confirmation in [Apply one change back](#apply-one-change-back).
    On success: *"Applied. Rent is now $1,450.00 in your budget."*
- A `VIEWER` sees the list, every scenario, every figure and every change, and gets no New, Edit,
  Remove, Rename, Delete or Apply control.

### Phone: More → Planner

- Same list, same create, rename and delete.
- A scenario has three segments: **Plan**, **Months**, **Debts**.
  - *Plan* is the item list with chips. Editing opens the real sheets with the scenario banner.
  - *Months* has one card per month: What's left real → scenario with the difference in words,
    committed the same, and a tap expands the four parts. 12/24 toggle.
  - *Debts* is the debt card.
- **Changes** opens from a header button, with **Apply to my budget…** on each.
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

The eleven endpoints above. Only `POST .../apply` writes to live tables.

### Attacks considered

1. **Another household's ids in a path, a target or a payload** (a category, account, bill or debt
   id inside an edit). The scenario and change resolve through the caller's household (`404`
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
   - `months` is capped at 24.
   - Debt projection is capped at 600 months by the ladder.
   - The scenario's item counts are capped at the live maxima, which bound the work per
     computation.
   - 10 scenarios and 100 changes cap stored data. 8 KB caps each payload, in the database as
     well as the service.
   - The comparison is about 2 × 24 period summaries from one load, plus two plan views (both
     strategies and both baselines each), and it is rate-limited per caller (30/minute) on the
     `TermsSolveRateLimiter` pattern: a fixed window, in memory, accepted for one household on one
     box (ADR-0026).
   - `against` takes only a scenario id of the household, so it can't fan out.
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
| Payload validity | the live request DTO + Bean Validation, on write and on apply; jsonb `CHECK`s |
| Limits | `PlannerService` under the household lock; `CHECK`s on size |
| Isolation | package structure + ArchUnit; `PlanInputs` records; `IsolationIT` |
| Rate limit | `ComparisonRateLimiter` (per caller, fixed window) |

### Accepted risks

- Who applied a change isn't recorded on the live row. This is the same gap bills and transfers
  already have (`bills-and-income.md`, Known gaps).
- The rate limiter is per instance, in memory, as `TermsSolveRateLimiter` already accepts.

## Edge cases

- **No bills, income, debts or goals:** the comparison renders zeros. The debt card says *"No debts
  in your plan"*, as `/debt-plan` does.
- **The month turns over** between two reads: the comparison starts from the new month. Changes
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
- **Debts in another currency:** grouped per currency on the debt card. The month figures are base
  currency, as the summary is (ADR-0022, ADR-0039).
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

- **Bill end dates and dated bill amounts** ("rent goes up in March", "the gym stops in June").
  The real bill model has neither: a bill's amount isn't effective-dated (ADR-0032) and it has no
  end date. A scenario-only field would be scenario-only maths. If wanted, it belongs to bills
  first, as ADR-0044 did for income, and the planner gets it for free. See owner question 3.
- **Freeing a cleared debt's minimum in future months' What's left.** The real summary doesn't do
  it, so the planner doesn't (owner question 2).
- **Editing recorded facts**: payments, receipts, contributions, transactions, transfers, account
  balances. A scenario is a plan, not a ledger.
- **Applying many changes at once.** The issue rules it out, and it would be a bulk overwrite with
  one confirmation.
- **Per-member private scenarios** (owner question 1), **exporting or sharing a scenario**, and
  **day-by-day cash flow**. The figures are monthly, as the plan is.
- **Replacing `/debt-plan`'s own what-if** (`GET /api/debt-plan/projection`). It stays: it's the
  one-number preview on that page, and the planner is the whole-plan version.
- **Writing repeating-envelope copies** for planned months (see `fill` above).

## Questions for the owner

1. **Shared or private?** Should every member see every scenario, or only the person who made it?
   *Recommended: shared with the household*, as the issue's "household data, stored and
   household-scoped like the rest" says. A plan for "new job in March" is usually a two-person
   conversation, and per-member hiding would be a new access rule inside a household for no
   security gain (they share the real data already). A `VIEWER` reads and never writes.
2. **Future What's left and cleared debts.** In the real plan and here, March 2027's What's left
   still counts a debt the ladder clears in January. Should it stop? *Recommended: not in 0.6.0
   and not in the planner alone.* Ship the planner on the real rule, with the sentence that says
   so. Open a follow-up ticket to make the **real** summary for a future month drop debts the
   ladder has cleared by then (an ADR, since it changes a shipped figure). The planner inherits
   it with no planner change.
3. **Bills that change or stop on a date.** "Rent goes up in March" and "the gym stops in June"
   can't be expressed, because the real bill model can't. *Recommended: a separate ticket adding
   an end date and effective-dated amounts to real bills* (the ADR-0044 pattern). The planner then
   gets them, and apply-back works. A planner-only end date would be a second copy of the
   projection rules.
4. **Does a scenario follow the real plan or freeze it?** The issue says "a private copy". This
   design stores only changes, so an untouched scenario always equals today's real plan, and
   paying a bill in real life shows in every scenario. *Recommended: follow the real plan.* It is
   the only way "unedited equals real" is true after day one, and a frozen copy would show
   differences nobody made. Duplicating a scenario (`copyOf`) covers keeping a variant.
5. **Limits and horizon.** *Recommended: 10 scenarios per household, 100 changes per scenario, a
   12-month default with a 24-month toggle.* More scenarios cost only storage. More months cost CPU
   on every comparison read, and 24 is what the issue asks for.

## Build plan

The migration is `V<next free>__scenarios.sql`. Take the next number at merge time, because other
tickets are adding migrations in parallel. Each slice ships on its own with its tests, and only the
last three are user-visible. `security-auditor` reviews slices 2 and 3.

1. **Backend: the load/compute seam.** No migration and no visible change.
   - `PlanInputs` and its loader.
   - Each read service gets a pure compute over it: bills, income, envelopes (`SUM` into Java),
     goals, debt figures, the payoff plan (`DebtFacts` on a debt value record, not the entity), and
     `PeriodSummaryService.summarise(PlanInputs, YearMonth)`.
   - Live methods become load → compute.
   - Done when the whole existing suite passes **unchanged** and a new `SeamIdentityIT` shows that
     every live response for 24 months on the demo fixtures is byte-equal before and after. This is
     the risky slice, so it ships alone.
2. **Backend: scenarios, changes, overlay, comparison.**
   - The migration, `planner` package, CRUD, `/items`, `ScenarioOverlay`, stale statuses,
     `/comparison` with `against` and the rate limiter, limits, and ArchUnit rules.
   - `ScenarioIdentityIT` and `IsolationIT` (below).
   - CHANGELOG under Unreleased.
3. **Backend: apply-back.** The per-kind mapping to live service methods, version check,
   consumption, id rewriting, `scenario-change-depends`, and one IT per kind.
4. **Web.**
   - `/planner` list, scenario page, item editing through the existing dialogs, comparison table,
     debt card, change list, and apply confirmation.
   - `tools/ui-check.sh` at both viewports, light and dark, with the screenshots read.
   - The `VIEWER` view.
5. **Phone.** More → Planner, the three segments, the real sheets with the banner, online-only
   writes, the cached read-only comparison, goldens (light, dark, RTL, text 2×). It can be built
   alongside slice 4 once slice 2 has merged, and ships in the same release.
6. **User guide.**
   - A Planner page written from the running UI (ADR-0012), with captures against the demo
     fixtures (ADR-0013). That needs a demo scenario added to `tools/ui/fixtures/demo-data.ts`,
     for example "Pay the car off early".
   - How a scenario follows the real plan, what apply does, and the freed-minimum sentence in
     plain words.

When the owner agrees the model, record it as an ADR (overlay on a load/compute seam, rejecting
copy tables and the shadow household). Add **Scenario** and **Change (scenario)** to the glossary
in slice 2, when the code uses them.

## Testing notes

- **`ScenarioIdentityIT`**: the pin the issue asks for.
  - On the demo fixtures, an empty scenario's comparison has scenario = real = `GET
    /api/periods/{p}/summary` for each of 24 months (every figure and breakdown item, to the
    cent), and scenario = real = `GET /api/debt-plan` (debt-free month, every payoff month, every
    group, interest saved, `excludedNoRate`).
  - For every change kind, adding a change and then undoing it restores identity.
  - A scenario whose changes are all `TARGET_GONE` equals real.
- **`IsolationIT`**:
  - Record every live read: summary × 24 months, `/debt-plan`, `/bills`, `/income`,
    `/envelopes`, `/goals`, the check-in's read, Home's endpoints, the reports, and an import
    preview.
  - Create a scenario holding every change kind and read its comparison and items.
  - Read every live endpoint again. Every response must be byte-equal. Assert the row counts of
    every live table are unchanged too.
- **`ScenarioDifferenceIT`**, with figures checked by hand on the demo data:
  - an income source from March raises March onwards and not February;
  - a bill starting next month changes nothing this month;
  - a $200 `extraPerMonth` on the car loan moves its payoff month and interest saved by the
    amounts `/debt-plan/projection` gives for the same extra;
  - a bill moved to a card shows a difference of zero.
- **`ApplyBackIT`**, one case per kind:
  - The live result equals calling the live endpoint with the same payload.
  - The change is gone, and the scenario's column is unchanged.
  - A wrong `targetVersion` is `409` and writes nothing.
  - A replay is `404`.
  - Two concurrent applies of one change write once.
  - A dependent change is `409 scenario-change-depends`.
- **Roles**: a `VIEWER` gets `403` on every write, apply included, under both transports, and
  `200` on every read. CSRF is required on the session.
- **Scoping**: another household's scenario, change, target id and payload id each give `404`.
- **Limits**: the 11th scenario, the 101st change, an 8,193-byte payload, `months=25`, the 31st
  comparison in a minute (`429`), and a scenario adding the 201st bill.
- **`PlannerDisclosureIT`**: no name, amount or payload in logs at `INFO` and `DEBUG`.
- **Architecture**: only `planner.service` uses `planner.persistence` and `ScenarioOverlay`.
  Compute functions take no `@Entity` type. The planner never calls `EnvelopeService.fill`.
- **Upgrade**: the migration on the demo fixture database leaves every existing table's rows and
  every live response unchanged (`SchemaMigrationIT` plus the identity read). Also a payload
  holding a field this release doesn't know is `UNREADABLE`, not a `500`.
- **Clients**: request builders send amounts as strings and only the fields changed. A difference
  is rendered with words, not colour alone. A negative What's left is shown negative. A `VIEWER`
  sees no control. The phone refuses writes offline without queueing.
