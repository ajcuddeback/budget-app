# User Documentation Workflow

How the customer-facing guide in `userguide/` gets written and kept true.

**Audience discipline first.** `docs/` is for developers and agents. `userguide/` is for people
using the app. Never mix them — a user guide with a word like "entity" in it has already lost
its reader, and a feature doc written in marketing prose is useless as a spec.

| | `docs/` | `userguide/` |
|---|---|---|
| Reader | developers, agents | people using the app |
| Answers | why is it built this way | how do I do this thing |
| Written by | `docs-curator` | `user-docs` |
| Source of truth | the decision, the spec | **the running app** |
| Screenshots | none | every guide, refreshed nightly |

## The workflow

Screenshots are off the feature and release path (ADR-0012, amended for issue #195). A change
ships the guide's **words** and **capture spec**; the nightly job redraws the pictures from `main`.

In a feature's pull request:

1. **Write or update the capture spec** in `tools/ui/specs/docs/`, tagged `@doc`. It walks the
   journey a real user takes and captures at each point they need to see where they are.
2. **Capture your guide alone**, to write from it: `tools/userguide-capture.sh --serve --grep <guide>`.
   Never the whole guide: that is the nightly job's.
3. **Read every screenshot** with the Read tool.
4. **Write the guide** from `userguide/_TEMPLATE.md`, following `userguide/STYLE.md`.
5. **Index it** in `userguide/README.md`.
6. **Check**: `tools/userguide-check.sh`
7. **Commit** the words, the spec, and, for a new guide, its new images. Changed images of an
   existing guide can wait for the nightly job; committing them is not required.

Every night, `.github/workflows/userguide-nightly.yml` runs `tools/userguide-nightly.sh` on `main`:
it recaptures every web screen against the fixtures on its own localhost (ADR-0013), re-copies every
phone screen from the goldens, keeps the manifest entry of every image whose bytes did not change,
and opens or updates one docs-only pull request, `userguide/nightly`, with only the images that
did. Merging it needs the owner. The `user-docs` agent then reads those images and fixes any
guide words they make wrong, in a pull request of its own (the nightly branch is rewritten from
`main` every night). The pictures may lag `main` by a day.

## Write from the app, never from the feature doc

The single rule that decides whether these guides are worth anything.

A developer feature doc says what we intended. The app is what shipped. They drift — a field
gets renamed, a step gets merged into another, a button moves. A guide written from intent then
tells the reader to click something that is not there. They hunt for it, fail, and conclude they
broke the app. That is worse than having no guide, because it destroys trust in the rest of it.

So the order is: capture, look, write. When the screen disagrees with the feature doc, **the
screen wins** — write what you see, and report the mismatch as a bug.

## Staleness is the real enemy

User docs do not fail loudly. They quietly start lying.

`tools/userguide-check.sh` catches this mechanically: every screenshot records the commit and
date it was taken, and the check warns when one predates the last change to `frontend/`. It also
finds missing images, orphans, and broken links.

Warnings are not build failures, but a stale screenshot is exactly how a guide starts lying. The
nightly job clears them: a byte-identical recapture renews an image's stamp, and a changed one comes
in its pull request. Don't recapture the whole guide in a change to clear them.

## Guides ship with the feature

A user-visible slice is not done until its guide's words exist. Same rule as tests and the feature
doc: written in the same change, not in a documentation sprint later. Documentation debt is repaid
at a terrible exchange rate — nobody remembers the edge cases three weeks on. Only the pictures may
follow, from the nightly job.

## Where the data comes from

Captures render the real UI against `tools/ui/fixtures/demo-data.ts`. The `doc` fixture
intercepts every `/api/**` request and answers it from that file, so a capture run involves no
backend, no database and no credentials. `tools/userguide-capture.sh` additionally refuses any
non-local target, with no override flag.

Two things follow:

- **Screenshots are reproducible.** The same bytes every run, so a re-capture differs only when
  the UI actually changed — which is what makes the staleness check meaningful.
- **Extending the guide means extending the fixtures.** Need an empty state, an overspent budget
  line, a very long account name? Add it to `demo-data.ts`. That is the only place guide data
  comes from.

See ADR-0013.

## Capture helper

```ts
doc.guide('add-an-account');            // filename prefix for this guide

doc.capture('name', 'caption');                          // viewport screenshot
doc.capture('name', 'caption', { highlight: locator,     // red ring
                                 step: 1 });             // numbered badge
doc.capture('name', 'caption', { focus: locator });      // crop to one element
doc.capture('name', 'caption', { fullPage: true });      // whole scrollable page
```

Desktop-only (1280×720) and single-project, so a guide shows one consistent view. Every capture
is stamped into `userguide/images/manifest.json`.

## Phone screenshots

The web capture cannot draw the Flutter app. The mobile golden tests can: every phone screen at
390×844, from fixtures recorded from the real API, byte for byte reproducible
(`mobile/test/goldens/png/<scenario>__<variant>.png`, rendered by `tools/mobile-check.sh`).

1. **List the shot** in `userguide/images/mobile-captures.txt`:
   `<guide-slug> <name> <golden-scenario> <caption>`.
2. **Copy**: `tools/userguide-mobile.sh` (add `--render` to re-render the goldens first; the
   nightly job copies without it, from the committed goldens). It
   copies the light variant to `userguide/images/<guide-slug>--<name>.png` and stamps the manifest
   like a web capture, plus `source`, the golden it came from.
3. **Read every image**, as for the web.

`tools/userguide-check.sh` judges an entry with a `source` under `mobile/` against the last change
to `mobile/`, not `frontend/`, and warns when the copy no longer matches its golden. A screen with
no golden is not invented: add the scenario to the golden tests first, or leave the step without
a picture and say so.
