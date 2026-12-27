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
| Banks' *Last updated* for kept-by-hand accounts | No server sends `lastActivityOn` (gap 3) | When gap 3 lands |
| The 0.8.2 status line and pending group on Banks | 0.8.2 is not on the redesign branch | Integration |
| Recapturing the guides' screenshots | One pass at the end of 0.9.0, as for phase 1 | End of 0.9.0 |
