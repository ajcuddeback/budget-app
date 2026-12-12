# Release email

When a release's APK has been built, signed and attached to the GitHub Release, the `notify` job
of `.github/workflows/release-apk.yml` emails the release notes and the APK to the addresses you
choose. Why it works this way: [ADR-0065](../adr/0065-each-release-is-emailed-from-ci-with-its-notes-and-apk.md).

Until you do the setup below and switch it on (step 4), the `notify` job is skipped (grey), not
failed, so a red run still means something is wrong with the release.

## What arrives

- Subject: `Budget Owl <version> is out`.
- The Release's notes (its `CHANGELOG.md` section), the APK's SHA-256 and a link to the Release.
- The APK attached, **unless** it is over 18 MB or the mail server refuses it. Then the same email
  arrives with a direct download link instead. **Gmail refuses every `.apk` attachment**, whether
  it sends or receives, so with a Gmail account on either end you get the link. Tap it on the phone
  to download and install.

## One-time setup

### 1. Choose the account that sends

Any mailbox with SMTP works. Use an app password, never the account's real password, and ideally a
mailbox used for nothing else, so a leaked password can only send mail.

| Provider | `SMTP_HOST` | Port | Password |
| --- | --- | --- | --- |
| Gmail | `smtp.gmail.com` | 465 | an [app password](https://myaccount.google.com/apppasswords) (needs 2-Step Verification) |
| Outlook.com | `smtp-mail.outlook.com` | 587 | an app password |
| Fastmail | `smtp.fastmail.com` | 465 | an app password |

### 2. Create the `release-email` environment

**Settings › Environments**. If `release-email` is already listed, open it: a release run made it,
with no rules. Otherwise select **New environment** and name it `release-email`. Then under
**Deployment branches and tags** choose **Selected branches and tags**, add a **Tag** rule `v*`
(and no other rule), and save. Leave **Required reviewers** off: you already approve the build this
follows.

The job checks this itself, and refuses to send until the environment allows exactly the `v*` tag:
without the rule, any workflow pushed on any branch could read the mail password and the addresses.

### 3. Add the secrets (and one optional variable)

```bash
gh secret set SMTP_HOST          --env release-email   # e.g. smtp.gmail.com
gh secret set SMTP_USERNAME      --env release-email   # the sending address
gh secret set SMTP_PASSWORD      --env release-email   # the app password
gh secret set RELEASE_EMAIL_TO   --env release-email   # you@example.com, partner@example.com
gh secret set RELEASE_EMAIL_FROM --env release-email   # optional; defaults to SMTP_USERNAME
gh variable set SMTP_PORT        --env release-email --body 587   # only if not 465
```

`RELEASE_EMAIL_TO` is a secret, not a variable, because this repository is public and so are its
run logs. The job never prints an address; it logs only how many were sent to.

### 4. Switch it on

```bash
gh variable set RELEASE_EMAIL_ENABLED --body true    # a repository variable, not an environment one
```

The next release emails. Unset it (`gh variable delete RELEASE_EMAIL_ENABLED`) to stop.

## When it goes wrong

| The `notify` log says | Do this |
| --- | --- |
| `must allow exactly one rule, the tag v*` | Fix the environment's deployment rules, step 2 |
| `SMTP_HOST is not set` (or another name) | Add that secret to the `release-email` environment, step 3 |
| `failed: SMTPAuthenticationError` | Wrong username or app password; make a new app password |
| `refused the message with the APK` | Expected with Gmail; the email went out with the link |
| `refused N recipient(s)` | Check the addresses in `RELEASE_EMAIL_TO` |
