# ADR-0065: Each release is emailed from CI with its notes and APK

- **Status:** Accepted
- **Date:** 2026-12-12
- **Deciders:** owner

## Context

The owner's household installs each Android release by hand or through Obtainium, and wants an
email when one goes out: the release notes and the APK. Releases are built and signed by
`release-apk.yml` (ADR-0048, ADR-0054). Sending mail needs a mail account's credentials in CI and
the recipients' addresses, and the repository is public.

This is the owner's release tooling, not part of the product: no self-hoster's instance sends or
needs anything (ADR-0016).

## Decision

`release-apk.yml` gets a third job, `notify`, that runs after `attach` has put the APK on the
Release. It downloads the same verified artifact, re-checks its SHA-256, reads the Release's notes
through the API, and sends one email with Python's standard `smtplib` from
`tools/ci/release-email.py`.

- **Secrets in their own environment.** `SMTP_HOST`, `SMTP_USERNAME`, `SMTP_PASSWORD`,
  `RELEASE_EMAIL_FROM` and `RELEASE_EMAIL_TO` live in a `release-email` environment restricted to
  `v*` tags. The recipients are a secret because the run log of a public repository is public.
  It has no required reviewer: it holds no signing key, and the owner has already approved the
  build it follows.
- **Apart from the key and the token.** The job holds no signing secret and has only
  `contents: read`; the step that holds `GH_TOKEN` holds no mail secret, and the step that sends
  holds no token, under any name. The job uses no action but checkout and download-artifact, and
  the secrets reach only a step's `env:`. `tools/workflow-check.sh` rule 9 enforces this, with
  sabotage self-checks.
- **Fail closed on a bare environment.** A release that ran before setup would have made
  `release-email` with no rules; the job refuses to send unless it allows exactly the `v*` tag.
- **Off until switched on.** The job runs only when the repository variable
  `RELEASE_EMAIL_ENABLED` is `true`, so it is skipped, not red, before setup.
- **Addresses never logged.** A failure prints the error's type and SMTP code, never its text,
  which servers fill with the refused addresses.
- **No third-party action.** Mail goes out through the standard library, so no new code runs next
  to the mail password.
- **TLS only.** Port 465 (implicit TLS) or 587 (STARTTLS, required); any other port is refused.
- **The notes always arrive.** If the APK is over 18 MB, or the server refuses the message with
  it, the email is sent again with the Release's download link and the checksum instead. Gmail
  refuses every `.apk` attachment, so a Gmail recipient always gets the link.

## Alternatives considered

| Option | Why not |
|---|---|
| A marketplace send-mail action | Third-party code beside the mail password, for what the standard library does in a page |
| GitHub's own release notifications ("Watch › Releases") | No attachment, needs a GitHub account per person, and the email is GitHub's |
| A transactional mail API (SendGrid, Mailgun…) | Another account and vendor; SMTP works with any mailbox the owner already has |
| Mail secrets as repository secrets | Any workflow pushed on any branch could read them |
| Zipping or renaming the APK to slip past Gmail | Gmail inspects archives; disguising a file trains people to open disguised files |

## Consequences

**Good:** the household hears about each release with no one doing anything; the email carries the
checksum the owner already publishes; a broken mail setup cannot affect the signed APK, which is
attached before this job starts.

**Bad / costs:** one more set of secrets to keep; a Gmail recipient gets a link, not the file;
if the mail account's password leaks, it can send mail as that account (use an app password on a
dedicated or low-value account, and revoke it there).

**Follow-ups:** none.
