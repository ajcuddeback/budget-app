# Conventions

Small agreed choices. Add with `/remember`. Newest at the bottom of each section.

## Naming

- Services are `<Noun>Service`. Never `Manager`, `Helper`, `Util`, `Handler`, `Processor`.
- Request DTOs are `<Verb><Noun>Request`; responses are `<Noun>Response`. Never `<Noun>Dto`.
- Integration tests end in `IT`; unit and slice tests end in `Test`. The Maven config keys off
  this, so the suffix is load-bearing, not cosmetic.
- Boolean accessors are positive assertions: `isArchived()`, not `isNotArchived()`.
- Angular feature folders are singular: `features/transaction/`, not `transactions/`.
  The API resource is plural (`/api/transactions`); the folder is not. Yes, they differ.

## Code organization

- Backend packages are organized **by feature first, layer second**:
  `com.budgetapp.transaction.web`, not `com.budgetapp.web.transaction`.
- Anything shared by three or more features moves to `common/`. Two is a coincidence.
- One public type per file. Nested records used only by their enclosing type may live inline.

## Structure

- `@Transactional` lives on service methods only.
- Controllers are thin: validate, delegate, map. No branching on business rules.
- Angular: routed page components are smart, everything under `components/` is presentational.

## Angular

- The official `angular-developer` skill is the source of truth for **framework** questions.
  `docs/guides/angular-style.md` is the source of truth for **project** decisions, and its
  override table names every point where we deliberately differ.
- Never pass `--ai-config` to `ng new`. It writes a competing agent config that fights the
  harness's routing; ours is `CLAUDE.md` at the repo root.

## Product invariants worth stating twice

- **Email + password login is permanent.** Any change that makes an identity provider, an
  internet connection, or an account with us *required* to log in is wrong by construction
  (ADR-0016, ADR-0018). Optional means optional.
- **Optional integrations default to off** — OIDC, bank connections, AI. A fresh instance does
  nothing the user did not ask for.

- **Every money action moves an account** (CLAUDE.md #13). Income originally wrote no
  transaction, so marking a paycheck received left the account unchanged (#87); debt payments and
  goal withdrawals had the same gap (#88, #89). No test checked a balance. Every write path that
  represents money moving now has a test asserting the account balance after it and after undo.

## Self-hosted constraints that recur

These bite every feature, not just authentication. Design against them from the start rather than
discovering them at the end:

- **There is no SMTP server.** Never make email delivery a required step. Anything that would
  "send a link" produces a link the user copies and shares; email is an optional enhancement when
  SMTP happens to be configured. (Invitations and password reset both landed this way.)
- **The instance may be internet-facing.** Anything open by default is open to whoever finds the
  server. Self-service registration is closed after the first user for exactly this reason.
- **Nobody is coming to help.** Every irreversible or lockout-capable action needs a recovery path
  that works from the host shell — the user has a terminal and nothing else.
- **Do not strand the last administrator.** The last `OWNER` of a household cannot be removed,
  demoted, or leave; password login cannot be disabled before OIDC is proven. Same failure shape,
  same answer: refuse the state that has no way back.

## Naming other products

- **Do not name other products as comparisons or precedents** in docs, ADRs, commit messages or
  code comments. Describe the *shape* instead — "self-hosted applications people already run at
  home", "the conventional licence for this category" — so the reasoning survives without
  anchoring this project to somebody else's.
- Naming a **competitor** in `docs/product/vision.md` is the deliberate exception: knowing who
  else is in the category, and where they are weak, is the point of that section.
- The rule exists because an argument that leans on "X does it" reads as derivative and stops
  being true when X changes. An argument that stands on its own does neither.

## Documentation

- Feature docs are `kebab-case.md`, named as a user would name the feature — and never using a
  word the glossary has reserved. "Account" means a money container here, so the auth feature doc
  is `authentication-and-households.md`, not `accounts-and-auth.md`.
- ADR filenames are `NNNN-imperative-title.md`, zero-padded to four digits.
- Every doc that states a rule links to the ADR or guide that established it, so the reader can
  find the reasoning rather than re-deriving it.
