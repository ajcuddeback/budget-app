# Progress: the warm redesign (direction A)

What has shipped of `redesign-a.md`, on which branch, and what was left for later and why. Newest
phase last. The plan says what each phase is; this file says what is true of the code.

## Branches

- `claude/redesign-a` — the 0.9.0 integration branch: phase 0 with 0.8.1 (`main` after PR #183)
  and the owner's decisions on the plan merged in, and the goldens the merge changed rebaselined.
- `claude/redesign-a-p1` — phase 1, off `claude/redesign-a`.
- `claude/redesign-a-p2` … `-p7` — phases 2 to 7, each off `claude/redesign-a`; merged back in
  order at integration (below).
- `claude/redesign-a-components` — the shared components (`app-place-tabs`, `app-icon`,
  `app-avatar` and the rest, with their Flutter twins), built by a separate session.

## Phase 0 — tokens, fonts and theme

Done on `claude/redesign-a-phase0`; see that branch's commits. Merging 0.8.1 changed 92 goldens
(0.8.1's new screens were drawn in the 0.8.0 look, and both sides had touched others); each was
regenerated from the merged code and read.

## Phase 1 — the navigation shell

**Done, both clients** (`docs/features/mobile-app.md`, *Redesign (A)*, "As built"):

- The places, the sidebar from 64 rem, the app bar and the floating bottom bar, More (a page on the
  phone, a drawer of the sidebar's list on a narrow web window), the tabs of Budget, Accounts,
  Plans and Settings, the *Needs you* and Check-in badges, the + button, and the jump bar (web).
- Every 0.8.0 route still opens. Web: `/envelopes` → `/budget`, `/plans` → `/goals`, `/settings` →
  `/preferences`; `/bank-connections/questions` beside the new `/needs-you`. Phone: every `/more/…`
  path is kept, each now inside its place's branch, and `/more/needs-you` is new.
- Devices and What's new are linked from Preferences, Categories from Household, on the web, since
  the sidebar has no More menu.
- Tests: `tools/ui/specs/app/shell.spec.ts` rewritten; `app.spec.ts`, `places.spec.ts`,
  `jump-bar.component.spec.ts`, `page-action.spec.ts`; `mobile/test/core/shell_test.dart`; the
  phone goldens that draw the shell (every screen's, Home and More among them) rebaselined.
- Guides: `use-nightjar-on-your-phone` rewritten for the new bar; every "More in the menu across
  the top" step rewritten for the place it now lives in.

**Deferred, and why:**

| What | Why | When |
| --- | --- | --- |
| Icons in the sidebar, the logo mark on the phone, the monogram avatar, the shared tab strip | Built on `claude/redesign-a-components`; each spot has a `TODO(<component>)` | When that branch is integrated |
| Kinds 5–7 in the *Needs you* count | The page shows kinds 1–4 until phase 2 adds the rest; a badge must not count a card the page lacks | Phase 2 |
| Reading `GET /api/needs-you/summary` | Merged on `claude/redesign-a`; its `total` counts kinds 6 and 7, which the phase 1 page does not show yet, so the shell keeps adding up the page's reads | Phase 2, with kind 5 added on the client |
| More's *"3 people"*, *"Checked 6:00 AM"*, the check-in's *"4 waiting"* | Each needs a read More does not make yet | Phase 2 or 7 |
| *Add spending* as a sheet over the page | Phase 3 builds it; the + opens *Record a transaction* on Transactions meanwhile | Phase 3 |
| Recapturing the guides' screenshots | One recapture pass at the end of 0.9.0 (coordinator's call); `tools/userguide-check.sh` warns 734 stale, and passes | End of 0.9.0 |

**For the owner:** labels are one name per place on both clients, so the phone's More says
*Check-in* and *What if…* where the mockup said *Weekly check-in* and *What if… planner*.

**Room for 0.8.2** (`redesign-a.md`, *0.8.2 additions*): the shell adds nothing to Accounts' or
Transactions' own pages, and a new Admin page such as Logs (`/admin/logs`, `/more/admin/logs`)
already counts as Settings in both clients' place model, so it opens with Settings marked. The
web's jump bar lists Settings pages by hand (`PAGES` in `jump-bar.component.ts`): add Logs there
when it lands.

## Phase 2 — Home and Needs you

Built on `claude/redesign-a-p2`, with `claude/redesign-a` (phase 1's shell and the API additions)
merged in. **Done, both clients** (`docs/features/dashboard.md` and `bank-connections.md`,
*Redesign (A)*, "As built"):

- Home: the hero and its five sentences, the set-up line, the check-in line, the matched line, Over
  by (when over) and Tips (whenever there is one), *Needs you* cut to three with the
  *Everything else is handled* footer and the next bank check (`nextCheckAt`), Coming up with
  paychecks, the envelope jars, Spending by category, Goals and debt, Accounts with net worth as
  its last line, and first run's three steps.
- *Needs you*: every kind, 1 to 7, with the note under each answer saying what the tap moves
  (recommendation 2), kind 5 *Kept by hand* (recommendation 1, recording its transaction and
  asserting the account balance), and *Everything else is handled.* (recommendation 3). On the
  phone it is phase 2's page inside phase 1's `/more/needs-you` route; phase 1's interim page and
  count were removed in the merge.
- The badges read `GET /api/needs-you/summary` and add kind 5 on the client (web `ShellState`,
  phone `needsYouCountProvider`); a server without the summary gets the reads added up.
- Tests: Home and *Needs you* specs and widget tests per card and per answer kind; the shell's
  summary count (`shell-state.service.spec.ts`, `app.spec.ts`, `shell.spec.ts`,
  `needs_you_screen_test.dart`); goldens rebaselined after the merge.

**Decided by the lead** (owner's instruction, 2026-12-27): Tips stay on Home on both clients
(`redesign-a.md`, decision 10).

**Deferred, and why:**

| What | Why | When |
| --- | --- | --- |
| Recapturing the guides' screenshots | One pass at the end of 0.9.0, as for phase 1 | End of 0.9.0 |
| More's *"3 people"*, *"Checked 6:00 AM"*, the check-in's *"4 waiting"* | Each needs a read More does not make; not part of Home or *Needs you* | Phase 7 |
| A browser mock that works the summary out from its own state | The mock answers 404 (an older server) unless a spec gives a body, so every other spec's badge still checks the reads; one spec checks the summary path | When the mock is next reworked |

## Phase 3 — Transactions

**Done, both clients**, on `claude/redesign-a-p3` (`transactions.md`, *Redesign (A)*, *As built
(phase 3)*): the day-grouped timeline with day totals, one chip per row and collapsed transfer
legs; the detail panel (web) and sheet (phone) that took over every old row button; the synced
lock with **Change it anyway**; and *Add spending*. API gaps 4 to 6 (source, payee, day totals) are
built, additive. The shared components (`app-avatar`, `app-status-chip`, `app-owl-note`, the sheet
and their Flutter twins) came in with this phase. What phase 3 left open was settled at
integration (`redesign-a.md`, *Integration decisions*, 5 and 6).

## Phase 4 — Budget

**Done, both clients** (`docs/features/envelopes.md`, *Redesign (A)*, "As built"), on
`claude/redesign-a-p4`, with phase 1's shell and the shared components merged in:

- Budget's *This month* tab at `/budget` (web) and the Budget tab's first page (phone): Still free
  with its bar, legend and *How is this worked out?*; the envelopes as jars on cards that open the
  envelope's log in the shared sheet; the nightjar's one fix (**Raise to** the envelope's `spent`, this
  month only, with **Undo**, and **Leave it** kept per device); the fresh month with **Repeat
  August's N envelopes** stopping at the first refusal; Spending by category (one shared card with
  Home) and Bills this month. Each card loads and fails on its own; a `VIEWER` gets no write control.
- The choices are pure functions with twin unit tests on the same cases (`data/budget.ts`,
  `domain/budget.dart`). No server change; the raise is the existing `PATCH` with
  `applyTo: THIS_MONTH`, and the note says no money moves (CLAUDE.md #13).
- Owner decisions 11 and 12 (decided by the lead): last month's envelopes, in a month that already
  has some, are offered after the jars on both clients; Budget's add buttons are **New envelope**
  and the *Add an envelope* card on both. Phase 4 left *Add envelope to this month* on Home; phase
  2's Home has none, so at integration adding an envelope is Budget's alone on both clients.
- Tests: `envelopes.page.spec.ts`, `budget.spec.ts`, `envelopes.spec.ts`, `money-flow.spec.ts`,
  `shell.spec.ts` (Budget's heading); `envelopes_screen_test.dart`, `budget_test.dart`; the
  envelope and Budget goldens rebaselined after the shell merge and read.
- Guides: *set-up-an-envelope*, *log-spend-in-an-envelope*, *change-what-you-set-aside*,
  *see-whats-left-this-month* reworded for the new places and cards.

**Deferred, and why:**

| What | Why | When |
| --- | --- | --- |
| The + opening *Add spending* with envelope chips | Phase 3 builds *Add spending* | Done at integration: Budget's + opens it, both clients |
| Recapturing the four guides' screenshots | One recapture pass at the end of 0.9.0 | End of 0.9.0 |
| A first-time reader trying the jars | The plan's mitigation for the metaphor: test with a non-spreadsheet person | Before 0.9.0 ships |

## Phase 5a — Accounts and Bills & income

**Done, both clients**, on `claude/redesign-a-p5a` (`claude/redesign-a` merged in, phase 1's shell
kept). What each screen built, and where it reads its section differently, is under *What was
built (phase 5a)* in `docs/features/accounts.md` and `docs/features/bills-and-income.md`.

- **Accounts:** the three groups (*Linked to your bank*, *Kept by hand*, *What you owe*), the
  currency card and the nightjar note, from one grouping rule on both clients. Kept by hand is fully
  usable by hand: **Add spending** on every hand-kept row, the type's pill (*Pay this card*,
  *Import a statement*, *Update the balance*), *By hand · Aug 9* from the new `lastActivityOn`, and
  **Update the balance** on a debt no bank sends.
- **Bills & income:** the tiles, *Still to pay*, *Paid* (three, then *Show all*), *Not due this
  month* and *Coming in*; every correction in a row's *More*. *Needs you*'s bill question about a
  bill still to pay sits under that list, and *Looks like a bill* says *"Adding it plans … No
  money moves."*
- **API gap 3** (`lastActivityOn` on `GET /api/accounts`) is built: additive, one grouped read,
  `AccountLastActivityIT`. No other server change; every Mark paid, Received and Pay a card still
  records its transaction as before (CLAUDE.md #13).
- **Owner decision 13** (`redesign-a.md`): the "Who owns it?" question, settled by the lead.
- Tests: the web specs (`accounts.page.spec.ts`, `bills.page.spec.ts`, `bills-month.spec.ts`,
  `accounts-overview.spec.ts`), the ui specs (`accounts.spec.ts`, `bills.spec.ts`,
  `bill-match.spec.ts`, `shell.spec.ts`), the phone tests (`accounts_screen_test.dart`,
  `bills_screen_test.dart`, `bills_month_test.dart`, `bill_suggestions_test.dart`) and the
  `accounts_`, `bills_` goldens rebaselined.
- Guides: the Accounts and Bills guides were walked through the new pages earlier in the phase;
  the last changes add *Add spending*, the dated *By hand* chip and *Update the balance*
  (*add-an-account*, *keep-a-loan-your-bank-cant-sync*), the question under Still to pay
  (*match-bills-to-your-bank-statement*) and the *No money moves* line
  (*turn-regular-charges-into-bills*). Screenshots wait for the one recapture pass.

**Room for 0.8.2** (`redesign-a.md`, *0.8.2 additions*; 0.8.2 is on `claude/release-0.8.2`, not
merged here). Each linked Accounts row keeps its bank facts in one slot under the row (`.row-status`
on the web, `_AccountRow`'s `below` on the phone), where the gap note and **Use the bank's balance**
live today:

| 0.8.2 addition | Where it goes |
| --- | --- |
| One calm bank status line per account | `app-bank-status` / `BankStatusLine` takes the row's status slot whole |
| *Pending at the bank* | Muted rows opening under that line; *Why they differ* gains the group in the gap note |
| *New* marker and *"N new"* | *"N new"* in the status line, linking to Transactions; the marker is on Transactions' rows (phase 3) |
| *"Filed under {date}"* | Transactions and the card page, beside the row it describes; nothing on Accounts moves |
| The stale-bank notice | In the status line, expanding, never a banner above the groups |
| *Use the bank's balance* with its double-count warning | Inside the gap note, beside the button, with *Correct anyway* |

A kept-by-hand row has no bank slot, so none of it can crowd out the hand-kept pills.

**Deferred, and why:**

| What | Why | When |
| --- | --- | --- |
| Sparklines (gap 7) | The plan draws them only "if the gap lands"; a new server read of daily balances | Its own change, with Net worth's history (phase 6) |
| *"$220.00 received so far"*, *"$1,693.10 paid"* (gap 11) | The bills doc keeps them as gaps "if the owner wants them"; the counts stand in | If the owner asks |
| Recapturing the guides' screenshots | The one recapture pass at the end of 0.9.0 | End of 0.9.0 |
| Merging 0.8.2 | Not this branch's call; the integration step does it | Done at integration |

## Phase 5b — Goals, Debt plan and What if…

**Done, both clients**, on `claude/redesign-a-p5b` (`goals.md`, *As built (Redesign (A))*;
`debt-plan.md`, *As built (web and phone, 0.9.0)*; `planner.md`): Goals as cards with the shared
avatar, chip and nightjar; the Debt plan's hero, rungs and planned-extras card; What if… with its
scenarios. No server change. Two bugs found in review were fixed at integration: *I've paid it*
now counts toward the planned extra it was tapped on (#186), and What if… acts on the scenario it
started with even after a quick switch.

## Phase 6 — the rest of the money screens

Branch `claude/redesign-a-p6`, off `claude/redesign-a` with phase 1 and the shared components
merged in. **Done, both clients**: Net worth, Things you own, Insights, the weekly check-in and
Banks, each to its feature doc's *Redesign (A)* section and that section's *Built* note
(`net-worth-history.md`, `assets.md`, `reporting.md`, `weekly-check-in.md`,
`bank-connections.md`).

- Every endpoint and request body is unchanged; no server behaviour changed. The check-in still
  records its surplus payments and set-asides through the same answers, and *I sold it* and *Add
  more* still record their transactions (rule 13); the backend's balance-asserting tests are
  untouched. `DemoFixtureIT` records this month's spending by category for the empty and
  two-currency households, because Insights reads it.
- API gaps show their fallbacks: *"On {day} it was $X."* until net worth history sends `change`
  (gap 8; the clients read it when it is there); only the *Kept* and *so far* tiles until reports
  send averages (gap 9); no metal change line (gap 10).
- Things you own has groups, not tabs; its old per-kind tabs and charts are gone on both clients.
- The owner's open question on the phone's Insights tiles, and two smaller choices, were decided
  by the lead on the owner's instruction (`redesign-a.md`, *Phase 6 decisions*, 10–12).
- Tests: the pages' specs and the phone's widget tests rewritten for the rebuilt screens, with
  every check on money, rights and disclosures kept; the tile rule tested at 390, 320 and double
  text on the phone, and at both projects and 320 in Playwright; the phone goldens of every phase 6
  screen and of the shell rebaselined after merging phase 1.

**Room for 0.8.2** (`redesign-a.md`, *0.8.2 additions*), which is on `claude/release-0.8.2` and not
yet on `claude/redesign-a`: on Banks, each linked account's sub line is where the status line
(`app-bank-status` / `BankStatusLine`) goes, with the stale-bank notice (0.8.2's *quiet* lines) as
its expanded line rather than extra notes; a muted *Pending at the bank* group goes under the
accounts, above **Link more accounts**. Both spots carry a comment in
`connection-card.component.html` and `bank_screen.dart`. 0.8.2 adds its quiet lines to the old
card's rows; at integration, move them into the status line there.

**Deferred, and why:**

| What | Why | When |
| --- | --- | --- |
| *Add your home* card on Things you own | The create call cannot start following the index in one step; a home is added with **Add something**, then **Follow house prices** | With a server change, if wanted |
| Banks' *Last updated* for kept-by-hand accounts | No server sends `lastActivityOn` (gap 3) | Done at integration, both clients |
| The 0.8.2 status line and pending group on Banks | 0.8.2 is not on the redesign branch | Done at integration: the status line, with pending as a count (*Integration decisions*, 3) |
| Recapturing the guides' screenshots | One pass at the end of 0.9.0, as for phase 1 | End of 0.9.0 |

## Phase 7 — Settings, Household, Admin, Sign in, first-run setup

**Done, both clients**, on `claude/redesign-a-p7` (`admin-console.md`, *Redesign (A)*;
`authentication-and-households.md`, *As built*): warm Preferences (with password change and Match
device), Household and the Join card, Admin, Devices reached from Preferences, Sign in and the
three-step first-run setup. A role change asks first, and Admin's optional features start folded
(*Owner decisions (2026-12-27)*). The words and captures of the Settings guides follow the new
screens.

## Integration (0.9.0)

Phases 2, 3, 4, 5a, 5b, 6 and 7, then `main` at 0.8.2, merged into `claude/redesign-a` in that
order, each with real merges, the cheap checks and a fix-up commit where they broke. No phase added
a migration, so the Flyway set is `main`'s. The #189 checklist:

- [x] **"Leave it" outlives sign-out** — cleared with the device's answers at sign-out on both
  clients, and the phone's memory of it follows the signed-in member.
- [x] **#186** — *I've paid it* counts toward the row it was tapped on (web and phone); What if…
  reads the scenario's id once, before it waits.
- [x] **The confirm dialog's tone** — a destructive question has a red button, any other the
  primary one (a role change, for one).
- [x] **Budget's + opens *Add spending*** — on both clients (*Integration decisions*, 1).
- [x] **The *Needs you* badge** is the server's summary plus kind 5, on both clients, after the
  merge with phase 1.
- [x] **0.8.2's bank additions** — the status line (Accounts, the card page, Banks), pending rows,
  the *New* marker and filter on the timeline, *Filed under*, the quiet-bank notice and the
  double-count warning; **Admin → Logs** in phase 7's Admin and the jump bar.
- [x] **Phase 6's four items** — *Last updated* on Banks, the status line on Banks, *Add your home*
  not built (*Integration decisions*, 4), and the one recapture.
- [x] **"Remember these shops"** — kept, and said under the switch (*Integration decisions*, 2).
- [x] **The planned-extras flake** — the debt page waited for its reads one after another and could
  draw before the planned extras came; it now reads them together.
- [x] **#187** — no test fixes "today" when its class loads; `tools/verify.sh` checks it.
- [x] **Phase 5a's two Lows** — an account's last activity ignores a post-dated row until its day,
  and is read from its own household alone.
- [x] **Phase 3's decisions** — *Integration decisions*, 5 and 6.

Merging 0.8.2's phone message lookup made a switch of about 4,500 cases that crashed the Dart
compiler in the golden runs; the generator now splits it by key prefix.

**Phase 8 (clean-up), done at integration:** the 0.8.0 token names are gone from both clients
(`tools/token-roles-check.sh` refuses them on the web; on the phone they no longer compile),
Caprasimo and Figtree are deleted, `design/canvas/sync-state.md` says it is history, 73 strings no
screen reads are removed, the unused web `PlaceTabs` and `InboxLine` are deleted, phase 1's
placeholder TODOs are resolved (the phone's tabs and icons), and the quick *Add envelope to this
month* is removed (*Integration decisions*, 9 to 11).

**User guide:** all 264 web captures re-taken and the 89 phone images copied from the rebaselined
goldens; 56 capture specs and the guides behind them rewritten for the redesigned screens, the Debt
plan's guide above all. Two bugs the captures found are fixed: What if… lost its tabs with a
scenario open, and under *My order* a debt's buttons crushed its name on the web.

**Still for a person:** a first-time reader trying Budget's jars (phase 4's mitigation), and the
release PR.

