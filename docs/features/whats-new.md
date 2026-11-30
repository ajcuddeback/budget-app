# What's new

**Status:** Shipped. What changed in each release, readable in the app by every member.

## What it does

- `GET /api/release-notes` answers `{ "releases": [{ version, date, whatsNew: [], fixed: [] }] }`,
  newest first, from the repository's `CHANGELOG.md`. The `[Unreleased]` section and every
  *Upgrading* section are left out: they are for the person running the server. Markdown (`**`,
  `_`, backticks, links) is stripped to plain text.
- It is authenticated like any other route and readable by any member, a `VIEWER` included. It holds
  no household data and is not public.
- It is parsed once at startup (`ReleaseNotesService`). A jar without the file answers an empty list.
- The build copies the root `CHANGELOG.md` into the jar (`maven-resources-plugin` in
  `backend/pom.xml`). The API image is therefore built from the repository root
  (`docker build -f backend/Dockerfile .`, and `docker-compose.yml`'s `context: .`), with
  `backend/Dockerfile.dockerignore` allowing only `backend/pom.xml`, `backend/src` and
  `CHANGELOG.md` into the context. The tests read `backend/src/test/resources/CHANGELOG.md` instead,
  so a release does not change what they expect.

## Screens

- **Web:** `/whats-new`, linked from the menu. Home shows *"Updated to {version} · See what's new"*
  when the newest release the server lists is not the one this browser last dismissed
  (`localStorage`). Text only, through interpolation.
- **Phone:** More → What's new, reading the same route through the cache. Home shows the same line
  for this app's own version until it is dismissed on this phone (a one-line file in Application
  Support, beside the theme choice); it needs no request.

## Out of scope

- No Markdown rendering, no per-user "unread" state on the server, and no version on `/api/meta`
  (ADR-0042 keeps that route a constant).
