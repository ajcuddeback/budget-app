# ADR-0085: Home answers *Needs you* in place, and the warm redesign replaces the Organic look and the More menu

- **Status:** Accepted
- **Date:** 2026-12-26
- **Deciders:** Repository owner (issue #180: "Option A looks amazing. I like it.")

## Context

The owner called the 0.8.0 UI "very utilitarian… not very impressive", easy for them and hard for
anyone else, and asked for every page to be redesigned. Three directions were mocked up; the owner
chose **A, "Warm & friendly"**. Three parts of A change a standing decision, so they are recorded
here rather than left in a mockup.

1. **Home writes nothing** (`dashboard.md`, Rules). Home showed one count, *"Budget Owl matched 3
   things from your bank · Review"*, and every answer happened on *Needs you* or in the check-in.
   A puts the top three *Needs you* questions on Home with their answers as buttons: *Yes, mark it
   paid*, *Same one*, *Sort them*. The rule existed to keep a `VIEWER` trivial and to stop Home
   growing a second, subtly different copy of each write.
2. **The brand type.** The Organic system set headings in Caprasimo, a heavy display face, and
   body text in Figtree. A uses Fraunces (soft cut) and Nunito. The heading face is the most
   visible brand choice after the owl, so it is the owner's call, and the owner made it.
3. **Navigation.** The web has one row, Home · Transactions · Budget · Accounts · **More**, where
   More opens a menu of every other page (fourteen entries with Admin and Banks). The phone mirrors
   it. People who were not the owner did not find the Planner, Goals or Net worth behind More.

## Decision

### 1. Home answers *Needs you* in place, through the endpoints *Needs you* already uses

- Home shows at most **three** open questions, in *Needs you*'s own order, each with the same
  answers as on *Needs you*. **Every answer calls the endpoint the *Needs you* page calls**, with
  the same body and the same `Idempotency-Key` handling (ADR-0063): `POST /api/bill-matches/{id}/mark-paid`
  and `/not-this-bill`; `POST /api/bank-matches/{id}/answer`; `POST /api/bank-pairs/rows/{transactionId}/answer`;
  `POST /api/bill-suggestions/links` and `/dismissals`; and, for a hand-kept bill (recommendation 1
  in `docs/plans/redesign-a.md`), `PUT /api/bills/{id}/occurrences/{dueDate}`. No endpoint is added
  for Home, and none is changed.
- **The card is one shared component** on each client (`app-inbox-item` on the web, its Flutter
  twin), so Home and *Needs you* cannot drift. An answer that needs more than one tap (pick an
  account, choose a category, fill in a new bill) **opens the same sheet** *Needs you* opens; Home
  never grows its own form.
- **Nothing new is calculated.** A card restates the figures its endpoint returns (amount, date,
  the usual range, the account). Home still never sums one card's figures with another's
  (ADR-0022, `dashboard.md`).
- **A `VIEWER` sees the cards without buttons.** The question and its figures stay, so a viewer
  knows what is waiting; the server already refuses a viewer's write, and the client does not
  offer one. "Sort them" (categories) is a link for everyone, because it only opens a page.
- **Check-in items stay in the check-in.** Answers inside the weekly check-in are versioned writes
  into its draft; Home shows the check-in's count and a button into it, as before.
- After an answer the card leaves with a one-line confirmation and **Undo** wherever the endpoint
  has one (an undo route or a delete), exactly as on *Needs you*.

### 2. Fraunces and Nunito replace Caprasimo and Figtree

Headings, page titles and a lone hero figure are set in **Fraunces** (SOFT 100, WONK 0); every other
string, and every column of money, in **Nunito**. Both are SIL OFL 1.1, self-hosted in
`design/fonts/` and bundled in the phone, never fetched (non-negotiable 9). Caprasimo and Figtree
are removed once both clients have moved (phase 0 of `docs/plans/redesign-a.md`).

### 3. A sidebar with tabs replaces the More menu on the web; the phone gets an inbox and a + button

- **Desktop web:** a left sidebar with five places, **Home · Transactions · Budget · Accounts ·
  Plans**, then **Every week: Check-in · Needs you** (with its count), then the theme switch,
  Settings and the signed-in member. Related pages become **tabs inside a place**: Budget = *This
  month · Bills & income · Insights*; Accounts = *Accounts · Things you own · Net worth*; Plans =
  *Goals · Debt plan · What if…*; Settings = *Preferences · Household · Banks · Admin*. Devices,
  Categories, Rules, Import, Calendar feed, Notifications and What's new are reached from
  Settings or from the page that uses them. Every existing route keeps working.
- **Phone, and the web below 64 rem:** an app bar with the *Needs you* inbox (its count) and the
  member's avatar; a bottom bar **Home · Transactions · Budget · Accounts · More**; a **+** button
  on Home, Transactions and Budget that opens *Add spending*. More becomes a short grouped list
  (Every week, Plans, Your money, Settings), not fourteen rows. The phone's **Bills** tab becomes
  **Budget**, whose first tab is the month and whose second is Bills & income.

## Alternatives considered

| Option | Why not |
| --- | --- |
| Keep Home read-only; show the count and send people to *Needs you* | The owner chose A, and a question one tap from its answer is the point of it. The count alone was the step people skipped |
| Home answers through a new `POST /api/home/answers` | A second contract for the same writes, which can only grow (CLAUDE.md #11). The existing endpoints are already household-scoped and role-checked |
| Let Home answer check-in items too | Check-in answers are versioned writes into a draft; a second place to answer would split the check-in (`dashboard.md`) |
| Keep Caprasimo, restyle everything else | Caprasimo has one weight and no soft cut; A's calm, readable tone depends on a softer serif. The owner approved the mockups with Fraunces |
| A system font stack, no web fonts | No download at all, but every platform would look different and the product would lose its voice. Self-hosting already keeps fonts private |
| Keep the More menu and add pages to it | It is what hid the Planner. Fourteen items do not get shorter by adding a fifteenth |
| Seven or eight top-level nav items | Too many for a phone's bottom bar, and web and phone would stop matching. Five places with tabs fit both |

## Consequences

**Good:** the most common answers are one tap from the first screen; Home and *Needs you* cannot
disagree because they share a component and endpoints; no server change for any of it; navigation
shows every place a household member needs without a hidden menu; one look on web and phone.

**Bad / costs:** `dashboard.md`'s "Home writes nothing" no longer holds, so Home's tests must cover a
`VIEWER` with no buttons and each answer's endpoint. Fraunces is a larger download than Caprasimo
(224 KB against 23 KB, cached after the first load). Every user guide capture with the old
navigation or type must be redone. The keyword table that picks category icons is English only
until categories carry an icon.

**Follow-ups:** the phases in `docs/plans/redesign-a.md`; the *Redesign (A), 0.9.0* sections of
each feature doc; the API gaps listed in the plan, each optional so the API only grows.
