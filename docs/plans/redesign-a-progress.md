# Progress: the warm redesign (direction A)

What has shipped of `redesign-a.md`, on which branch, and what was left for later and why. Newest
phase last. The plan says what each phase is; this file says what is true of the code.

## Branches

- `claude/redesign-a` — the 0.9.0 integration branch: phase 0 with 0.8.1 (`main` after PR #183)
  and the owner's decisions on the plan merged in, and the goldens the merge changed rebaselined.
- `claude/redesign-a-p1` — phase 1, off `claude/redesign-a`.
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
- Guides: `use-budget-owl-on-your-phone` rewritten for the new bar; every "More in the menu across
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

## Phase 4 — Budget

**Done, both clients** (`docs/features/envelopes.md`, *Redesign (A)*, "As built"), on
`claude/redesign-a-p4`, with phase 1's shell and the shared components merged in:

- Budget's *This month* tab at `/budget` (web) and the Budget tab's first page (phone): Still free
  with its bar, legend and *How is this worked out?*; the envelopes as jars on cards that open the
  envelope's log in the shared sheet; the owl's one fix (**Raise to** the envelope's `spent`, this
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
| The + opening *Add spending* with envelope chips | Phase 3 builds *Add spending*; the + opens *Record a transaction* on Transactions meanwhile, on both clients | Phase 3 |
| Recapturing the four guides' screenshots | One recapture pass at the end of 0.9.0 | End of 0.9.0 |
| A first-time reader trying the jars | The plan's mitigation for the metaphor: test with a non-spreadsheet person | Before 0.9.0 ships |
