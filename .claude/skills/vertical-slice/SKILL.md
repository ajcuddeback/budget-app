---
name: vertical-slice
description: Build one feature end to end — migration, backend, API, frontend, tests, docs — in the right order with the right specialists. Use when implementing a feature from the roadmap. Invoked as /vertical-slice <feature-name>.
---

# Build a vertical slice

A slice is database → API → UI → tests → docs for **one** feature: shippable on its own. Never
build horizontally ("all the entities first") — that produces a lot of untested code that
proves nothing works.

A bug is not a slice: use `/fix`.

## 0. Orient

Read `CLAUDE.md`, the feature doc, and `docs/architecture/overview.md`.

**No feature doc? Run `/feature-doc` first and stop here.** Building without a spec produces
the wrong thing, confidently.

## 1. Threat-model it

Run `/threat-model` for the feature before writing code — cheaper than discovering the
authorization gap in review. Fold the result into the feature doc's security section.

## 2. Schema and backend, with their tests — `spring-api` agent

Flyway migration, entities, repositories with owner-scoped finders, constraints, indexes; then
domain, service (rules + transactions + authorization), controller, DTOs with validation, error
mapping. Feature-first package layout. The migration lands before the code that uses it.

## 3. Its tests, by the same agent

Whoever writes the code writes its tests. The mandatory set from `docs/guides/testing-style.md` —
including the ADR-0008 test that user B gets `404` on user A's resource — plus whatever this
feature specifically needs, and an `*UpgradeIT` for a migration. Run them. There is no separate
schema or test agent (issue #195): a hand-off for each cost more context than it saved.

## 4. Frontend, with its tests — `angular-ui` agent

Lazy route, smart page, presentational components, typed service and forms, and their specs.
Amounts stay strings.

## 5. Look at it — `ui-validator` agent

```bash
tools/ui-check.sh --serve --grep <feature>
```

Then **read the screenshots it prints**. Accessibility violations, console errors, and layout
overflow come back automatically; whether the screen actually looks finished is a judgement you
can only make by opening the images. A slice with green tests and an unusable mobile layout is
not done.

## 6. Mobile — `flutter-ui` agent

If the slice adds or changes API surface the mobile app uses, the Flutter client follows in the
same slice or the one immediately after — never "later", which is how a companion app rots.

Mobile does not start at all until slices 1–5 exist (ADR-0019): a client built against endpoints
that do not exist is worse than no client.

`ADR-0006` applies here too — Dart's `double` has exactly the floating-point problem the ADR
exists to prevent. Amounts arrive as strings; keep them that way.

## 7. Document it for users — `user-docs` agent

If the slice is user-visible, it ships with its guide's words and capture spec. Capture this
guide alone, to write from it:

```bash
tools/userguide-capture.sh --serve --grep <guide>
```

Read the screenshots, then write the guide in `userguide/` **from what you saw** — never from
the feature doc. Never recapture the whole guide: the nightly job redraws every screen from `main`
and proposes only the images that changed (ADR-0012, amended). Writing it is also a second review pass: a step that's hard to describe
clearly is usually a design problem worth fixing now.

## 8. Security review — `security-auditor` agent

Run it on the whole slice, including work you did yourself. Fix everything Critical and High
before proceeding; record any accepted Medium in the feature doc with the reasoning.

## 9. Verify

```bash
tools/verify.sh changed
```

Then push and read CI's result on that head SHA: CI runs the full `tools/verify.sh`, sharded, in
about 20 minutes, and the slice is done only when it is green (CLAUDE.md non-negotiable 7, `/verify`).
Don't run the full gate locally: one machine takes about 2½ hours. If CI fails, fix it — or say
plainly what's broken and why. Two failed rounds on the same problem: stop and ask the owner.

## 10. Close the loop

- Update the feature doc: status, and any behavior that changed during implementation.
- `/adr` for structural decisions made along the way; `/remember` for smaller ones and for
  anything that surprised you.
- Update the status in `docs/roadmap.md`.
- Commit with a message referencing the feature doc.

## Order matters

Don't skip ahead to the UI because it's more visible. A slice with a beautiful frontend and an
unscoped query is a data breach with good typography.
