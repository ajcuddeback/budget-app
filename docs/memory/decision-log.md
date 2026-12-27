# Decision Log

Smaller decisions that don't warrant a full ADR but shouldn't be silently re-litigated.
Newest first. Add with `/remember`.

If a decision has real reversal cost or a genuine rejected alternative, write an ADR instead
and link it from here.

---

### 2026-12-25 — The balance side is said in plain words, not accounting idioms (#160)

The owner read *In the black* as "in the blank". The choice beside a balance is now *Money in it* /
*Below zero (overdrawn)*, and on a card *I owe this* / *Card owes me* (group names *Money in it or
below zero*, *Who owes whom*). Same keys, new values, web and phone. *Card owes me (in credit)* was
tried and cut: on the phone's bank-link card it broke as "(in / credit)". Don't bring the idioms
back as button text; "overdrawn" survives only as a bracketed hint.

### 2026-12-23 — A balance is typed as a figure and a side; a card as what is owed (#147)

The opening balance and *Correct balance* used to take a signed number, and accounts.md said the
UI should not "ask for a positive number and guess a sign from the type". The owner could not type
a minus on Android (Samsung's `.-` key), the iPhone number pad has none, and a phone browser is
the same. So both clients now ask for the figure unsigned with an explicit choice beside it: a
card *Owed* / *In credit*, anything else *In the black* / *Overdrawn* (accounts.md, *Entering a
balance*). Nothing is guessed: the choice is on screen, the type only sets its default.

The conversion is client-side and the API is unchanged (it only grows), so an older phone, the
bank-balance prompt (which prefills the ledger's signed figure) and scripts all keep working.
A typed minus is the app's own signed value everywhere: on a card `-400` means 400 owed, the way
the app shows card balances and the habit the owner had when filing #147; on any other account it
means overdrawn. The choice beside the field then says which, in words, before anything is saved.
Rejected (the owner's call): reading the minus against the label, so that a minus on *Owed* meant
in credit. It was consistent on paper but broke the habit the bug came from.

---

### 2026-08-29 — CodeQL caught an XSS pattern in the security harness itself

The first successful CodeQL run failed the PR with 2 high + 1 medium alerts, all in
`tools/ui/specs/docs/mock-api-selfcheck.spec.ts`: a fixture page building table rows with
`innerHTML` and string concatenation from a fetched response.

Not exploitable — the data is our own fixture, served by our own mock, in a Playwright-driven
page. Fixed anyway, with `createElement`/`textContent`, for three reasons that all outrank
exploitability:

1. A fixture is an example. Agents start new specs from existing ones, so the pattern spreads.
2. `angular-style.md` bans `innerHTML` with response data. A fixture demonstrating what the
   style guide forbids undermines the guide.
3. It would have failed CodeQL on every future run, and a permanently red security check is
   precisely how a team learns to ignore CI.

Worth noting the harness caught this in the harness. The security tooling's first real find was
its own author's code — which is the argument for having it point at everything, not just the
application.

---

### 2026-09-07 — Keep the coverage number, and add what actually measures test quality

The owner agreed coverage should not be chased but insisted the metric still be *met* — and that
it must not displace tests that logically catch edge cases. Both halves are right, and holding
them together needed more than prose.

The gap was the familiar asymmetry: coverage had a mechanism, "write good tests" had a paragraph.
So three layers were added (ADR-0024), each answering a question the one below it cannot:

- **Mutation testing** (PIT, Stryker) — changes the code and checks a test *fails*. Not gameable
  by assertion-free tests, which is precisely coverage's blind spot. Scoped to changed classes on
  PRs because a slow gate is a disabled gate.
- **ArchUnit** — makes the dangerous shape unwritable rather than reviewable: no repository
  method returning financial data without a `householdId`, no `web` → `persistence`, no `double`
  for money.
- **Property tests** — for money and dates, where the interesting inputs are the ones nobody
  enumerated: edge cases written out, plus a seeded sample (testing-style.md).

Coverage stays a hard gate. What changed is that meeting it is no longer mistaken for evidence.

The honest cost, recorded in the ADR: four tools where one would be normal for a project this
size. Justified by the two conditions actually present — largely AI-generated code, and other
people's money.

---

### 2026-09-07 — CI now enforces "a skip is not a pass" instead of printing it

`tools/verify.sh` had said *"a skip is NOT a pass"* in its output for weeks, and nothing enforced
it. If Docker had been unavailable on a runner, integration tests would have silently skipped and
CI would have gone green — on the tests that matter most (ADR-0009).

Fixed by distinguishing two kinds of not-run. `skip()` stays benign for a stack that does not
exist yet. New `missing()` — for tooling that *should* have been there — warns locally so you
still get partial signal, and **fails when `CI` is set**. Proven both ways before committing.

CI additionally asserts Docker before running the gate, so the failure names its reason.

The general shape, for the third time this project: **when you find yourself writing the same
caution in output or prose, you are missing a control.** Same lesson as the demo-data warning that
needed fixtures, and the scaffolding rules that needed a hook.

---

### 2026-09-07 — Coverage gates, and reconciling them with "we don't chase a number"

Added JaCoCo and Vitest coverage thresholds that fail the PR. That contradicted the existing
guidance, so the guidance was rewritten rather than quietly ignored: coverage is **a floor, not a
target** — a smoke alarm for "no tests were written", not a quality measure, since code can be
fully covered by tests asserting nothing.

Thresholds are higher on `service/` and `domain/` where the rules and money live, and DTOs,
generated code and config are excluded because covering them measures nothing. Stated explicitly:
if you are choosing between raising coverage and writing one of the mandatory security tests,
write the mandatory test. An endpoint with 95% coverage and no cross-household test is a data
leak with good statistics.

---

### 2026-09-05 — Budget App became Budget Owl: a self-hosted product for households

The project stopped being one person's budgeting app and became an open-source, self-hostable
product in the shape of the self-hosted applications people already run at home. Recorded across
ADR-0016 (product), 0017 (households), 0018
(auth), 0019 (Flutter), 0020 (bank connections) and 0021 (licence, proposed), with the product
strategy itself in `docs/product/vision.md` — a `docs/product/` area that did not previously
exist, because the harness had nowhere to put "what is this and who is it for".

Six ADRs in one sitting is a lot, and most were written *before* any of the code they constrain.
That is the point: households as the ownership root and the auth transport both get much more
expensive after slice 2 ships.

---

### 2026-09-05 — Self-hosting reversed an auth recommendation I had just made

Asked how to handle auth once a mobile app was coming, I recommended moving to external OIDC
(Keycloak or Auth0) — ADR-0004's own named successor. One message later, learning the product
would be self-hosted, that answer became clearly wrong: you cannot require someone to run an
identity provider, or pay a SaaS, to log into their own budget app on their own hardware.

The correction is worth keeping because the reasoning error is a general one. I had optimised
for the *technical* question in front of me (mobile clients need tokens) without knowing the
*deployment* constraint, and the deployment constraint dominated. Landing point: first-party auth
plus **optional** OIDC, with opaque server-side tokens for mobile so revocation survives.

Generalises: an architecture recommendation is only as good as your knowledge of where the thing
runs. Ask about deployment before recommending an auth model.

---

### 2026-08-29 — Deleted the legacy app; the doc is what made it safe

Removed `client/`, `server/`, `images/` and the root MERN `package.json`. Clean slate, no parity
obligation (ADR-0015).

Worth noting *why* this was low-risk: `docs/domain/legacy-app.md` was written a few days earlier
specifically so nobody would have to read the old code. That document turned out to be the thing
that made deleting the code safe — the reference had already been extracted, so the source was
redundant.

Generalises: writing down what a system does is also what lets you delete it.

---

### 2026-08-29 — CI's first real run failed, and the harness could not have caught it

`tools/verify.sh` passes locally and skips gracefully when `backend/` is absent. The CI job still
died in seven seconds, because `actions/setup-java` with `cache: maven` errors outright when no
`pom.xml` exists — it failed *before* the gate ran.

The lesson is about scope: a local gate proves the repository is healthy, not that the workflow
wrapping it is. Workflow YAML only gets tested by running on the real runner, so treat the first
push of any new workflow as unverified regardless of how green things look locally.

CodeQL had the same shape — `java-kotlin` autobuild fails on a repository with no Java source, so
that language is added when `backend/` lands rather than sitting permanently red. A check that is
always red teaches people to ignore CI.

---

### 2026-08-28 — Two sources of guidance need a stated precedence and an enumerated exception list

Adopting Angular's official skills alongside our own style guide created the exact risk the
harness exists to remove: two documents telling an agent different things.

Resolved not by picking one, but by scoping them — the skill owns *framework* questions, our
guide owns *project* questions — plus an **override table** listing every point where we
deliberately differ.

The table is the important half. "Our guide wins" alone is unusable: an agent cannot tell which
of a hundred statements is a deliberate override and which is our guide simply being out of
date. Enumerating the exceptions makes them countable, reviewable, and removable when upstream
catches up.

Generalises to any vendored guidance: state the precedence, then list the exceptions.

See ADR-0014.

---

### 2026-08-28 — Switched Angular tests from Jest to Vitest

Angular's skill assumes Vitest, which is now Angular's default runner; Jest needs
`jest-preset-angular` and is drifting toward legacy. Changed while it costs nothing — no
frontend code exists yet.

An example of adopting upstream guidance actually changing our mind rather than being overridden.

---

### 2026-08-28 — Prefer a mechanism over a warning, and notice when you've written a warning

The first version of the capture pipeline handled the "don't screenshot real data" risk with
four copies of a warning and an unrestricted `--url` flag. It was corrected to fixtures plus a
local-only guard with no override (ADR-0013).

The general lesson, worth applying beyond this case: **when you find yourself writing the same
caution in several files, that is a signal you are missing a control.** Repetition is what
people reach for when the mechanism isn't there. The fix is usually not a better-worded warning.

Related: the underlying gap was a missing capability. There were no fixtures, so a populated
screenshot required a real instance, so a warning was needed to compensate. Warnings often mark
the spot where something wasn't built.

---

### 2026-08-28 — User guide is a separate tree with a separate agent

`userguide/` sits beside `docs/`, not inside it, and is written by `user-docs` rather than
`docs-curator`. Different reader, different vocabulary, different source of truth: developer docs
come from decisions and specs, the user guide comes from the running app.

Keeping them apart also protects the routing in `CLAUDE.md` — an agent looking for a spec would
otherwise land in a how-to guide.

See ADR-0012.

---

### 2026-08-28 — Self-check output never lands in committed directories

The user-guide capture self-check originally wrote its proof-of-pipeline screenshots straight
into `userguide/images/`, where they showed up as permanent orphans and would have been
committed as repo bloat.

Self-checks now write to `tools/ui/artifacts/`. General rule: a self-check proves machinery
works; its output is never content, and it should never touch a directory that gets committed.

---

### 2026-08-28 — UI harness lives in tools/, not frontend/e2e/

Put the Playwright harness in `tools/ui/` rather than the conventional Angular `frontend/e2e/`.

Reasons: it must work before `frontend/` exists (it does — `--selfcheck` passes today); it is
developer tooling rather than app code; and it can be pointed at any URL, including the legacy
app, which makes parity comparison possible during the rewrite.

Cost: diverges from Angular convention, so people may look for it in the wrong place.
Mitigated by pointing at it from `CLAUDE.md`, `tools/README.md`, and the roadmap.

See ADR-0011.

---

### 2026-08-28 — Screenshot review is a required step, not an optional one

The harness prints absolute screenshot paths and the report tells the agent to open each with
the Read tool. The `ui-validator` agent, the `/ui-check` skill, and the guide all state that
reporting on the UI without having read the screenshots is worse than reporting no check.

This is a soft control — an agent *can* skip it. It's stated in three places because that is the
only enforcement available: the value of the harness is entirely in step 3, and a run that stops
at "tests passed" recreates the exact blind spot it exists to remove.

---

### 2026-08-27 — Harness built before any rewrite code

Set up `CLAUDE.md`, `docs/`, agents, skills, and hooks **before** writing a line of Angular or
Spring. The reasoning: conventions established after the code exists have to fight the code.
Established first, they're free.

Cost: no running app yet. Accepted deliberately.

See ADR-0010.

---

### 2026-08-27 — Legacy app kept in-tree, marked read-only

`client/` and `server/` stay until feature parity, as a behavioral reference. To stop agents
reading or copying them, `CLAUDE.md` marks them read-only, a `PreToolUse` hook blocks writes to
them, and `docs/domain/legacy-app.md` documents their behavior so nobody needs to open them.

Alternative rejected: delete immediately. Loses the reference too early.

---

### 2026-08-27 — Four public endpoints, everything else denies by default

`POST /api/auth/register`, `POST /api/auth/login`, `POST /api/auth/logout`, `GET /api/auth/me`
are the only routes reachable without a session. Spring Security is configured deny-by-default
so a new controller is protected the moment it exists, without anyone remembering to add a rule.

Adding a fifth public endpoint is a reviewed decision, not a config tweak.

---

### 2026-08-27 — `NUMERIC(19,4)` rather than `(19,2)`

Four decimal places so proportional allocation, interest, and splits keep precision through
intermediate steps. Rounding to two happens once, explicitly, at the end.

See ADR-0006.

---

### 2026-11-21 — Prettier is checked in the gate, as spotless is for Java

The backend has had `spotless:check` in `tools/verify.sh` since slice 1. The frontend had `lint`
and nothing about formatting, and `.prettierrc` lived in `frontend/` — so **43 files had drifted
from the house style**, and `.claude/hooks/format-changed.sh` reformatted whichever of them a
session happened to touch, inside whatever commit that session was making.

That is a bad failure mode: it puts unrelated whitespace churn in feature commits, and it bit an
agent in slice 8 that had to revert seven files it never meant to change.

So: a root `.prettierrc` (added in slice 7), one formatting pass over `frontend/src`, and
`npm run format:check` added to the frontend gate.

`tools/` and `userguide/` are **not** covered yet. They are reached by the same hook and will
drift the same way; the pass was scoped to `frontend/` only because another session was editing
`userguide/` at the time.

### 2026-12-27 — A correction to an estimate rule may move an upgraded install's balances

Non-negotiable 11 says existing rows keep meaning what they meant. It does not say a *derived*
figure never changes. In 0.8.1, #176 (G9) made an `ESTIMATED` debt balance count the minimum as
paid in every unlogged month since the anchor, before the last payment as well as after it. On an
upgraded install that lowers the estimate of any hand-kept debt with an unlogged month before its
last payment, and the last payment's stored `balance_after` no longer equals *Balance now*.

The owner chose this over a per-payment marker that kept the old rule for old payments: one rule
is simpler, the old rule made balances jump up, and one *Set balance* fixes an estimate that is
off. So: a correction to how a figure is **derived** may move it on upgrade, provided the release's
Upgrading note says so in plain words and how to put it right, and the upgrade ITs re-pin only the
figure that moved, with a note naming the change. Stored rows are still never rewritten.
