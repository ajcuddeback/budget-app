# Android release signing

For the repository owner. This is how the Android app gets the release key it is signed with, and
how a published GitHub Release turns into an APK that Obtainium installs and updates (issue #38,
[ADR-0048](../adr/0048-apks-are-signed-with-an-owner-held-key-and-built-by-ci-on-published-releases.md)).

**Why it matters.** Android installs an update only when it is signed with the same key as the app
already on the phone. One key, kept by you, used by CI for every release, is what lets every
release install over the last. **A lost key means every phone uninstalls and reinstalls. A leaked
key lets someone else make an "update" that phones accept.** Steps 1 to 6 happen once; steps 7 and
8 happen at every release.

The key never goes in the repository, an issue, a pull request, a chat or a log. It exists in three
places only: the GitHub secrets, your password manager, and (briefly, while you set it up) a folder
on your own computer that is **not** the source checkout.

## Release certificate

The certificate every APK on GitHub Releases is signed with, Nightjar and Budget Owl alike: the
key did not change when the app id did (ADR-0091). Compare it with what `apksigner` prints for a
downloaded APK (step 8).

| | |
| --- | --- |
| Certificate SHA-256 | `87:3B:E8:DB:F7:61:50:A3:A7:4C:85:23:68:79:73:4B:3F:AF:CD:D6:99:39:FE:37:B5:FD:C1:99:59:58:CB:D3` |
| First signed release | 0.5.3 |

The packages signed with it:

| Package | Releases | Google developer verification |
| --- | --- | --- |
| `app.nightjar.night_jar` (Nightjar) | 0.10.0 and later | Registered with this certificate, limited-distribution account; **In Review** at Google as of 2026-12-29 |
| `app.budgetowl.budget_owl` (Budget Owl) | 0.5.3 to 0.9.1; never again | Refused ("already seen"), which is why the id changed |

`release-apk.yml` refuses an APK whose package is not `app.nightjar.night_jar`. Never change the
package again: every phone would have to install the app afresh, as at 0.10.0.

## 1. Generate the key

On your own computer, with a JDK installed (`keytool` comes with it), in a new folder outside the
source checkout:

```bash
mkdir -p ~/budget-owl-signing && chmod 700 ~/budget-owl-signing
cd ~/budget-owl-signing
keytool -genkeypair -v \
  -keystore budget-owl-release.jks \
  -storetype PKCS12 \
  -alias budget-owl \
  -keyalg RSA -keysize 4096 \
  -validity 10000
```

- `keytool` asks for a password, then for a name and organisation. Use a long random password from
  your password manager. **Type it at the prompt; never put it on the command line** (`-storepass`),
  where it lands in your shell history.
- The names are written into the certificate, which anyone can read from the APK. `Budget Owl` for
  the name and your own name for the organisation is enough; nothing else is needed.
- A PKCS12 keystore has one password for the store and the key. `keytool` does not ask for a second
  one; the key password **is** the store password.
- 10000 days is about 27 years. Android has no way to renew a certificate without a key change, so it
  has to outlast the app.

## 2. Back it up, before anything else

In your password manager, make one entry called **Budget Owl Android release key** holding:

- the file `budget-owl-release.jks`, as an attachment;
- the password;
- the alias, `budget-owl`;
- the certificate SHA-256 from step 6, once you have it.

Keep a second copy somewhere that is not the password manager's cloud, such as an encrypted USB
stick in a drawer. Then **test the backup**: download the attachment to a new folder and run
`keytool -list -keystore budget-owl-release.jks` against it. It asks for the password and lists
one `PrivateKeyEntry` named `budget-owl`. If it doesn't, the backup is not a backup yet.

## 3. Base64 it

GitHub secrets are text, so the keystore goes in as one line of base64.

```bash
# Linux
base64 -w0 budget-owl-release.jks > budget-owl-release.jks.b64
# macOS (does not wrap lines)
base64 -i budget-owl-release.jks -o budget-owl-release.jks.b64
```

You paste this file's contents in step 5 and delete it straight after.

## 4. Create the `android-release` environment

An environment's secrets reach only a job that names that environment and runs on a ref it allows.
That keeps the key away from any workflow pushed on a branch, which repository-level secrets would
not.

1. On GitHub, go to the repository's **Settings › Environments**, and select **New environment**.
2. Name it `android-release` and select **Configure environment**.
3. Under **Deployment branches and tags**, choose **Selected branches and tags**, select **Add
   deployment branch or tag rule**, choose **Tag**, enter `v*` and select **Add rule**.
4. Then protect who can make such a tag: **Settings › Rules › Rulesets › New ruleset › New tag
   ruleset**. Name it `release tags`, set **Enforcement status** to **Active**, add the target
   `v*` (**Include by pattern**), tick **Restrict creations**, **Restrict updates** and **Restrict
   deletions**, add **Repository admin** to the bypass list, and select **Create**.
5. **Required reviewer (mandatory).** Back in the `android-release` environment, tick **Required
   reviewers**, add yourself, leave **Prevent self-review** off (so you can approve your own run), and
   select **Save protection rules**. Leave **Allow administrators to bypass configured protection
   rules** off too: you are the only administrator, so turning it on would only let you skip your own
   approval, but off means a mistake or a hijacked admin session cannot. The environment only checks
   the ref's name, and anyone with write access, or any workflow on any branch, can create a `v*` tag
   whose own workflow file then reads the secrets. The reviewer is the gate: **no run reads the key
   until you approve it.**
6. **Before you approve any run**, check all of these on the run's page, and reject it if any is not
   true (someone could have made a `v*` tag, with a workflow of their own, before you merged):
   - the workflow file is `.github/workflows/release-apk.yml`;
   - the event is `workflow_dispatch` started by `github-actions[bot]` from the **Release** run of the
     merge you just made, or `release` for a Release you published by hand;
   - the commit is the merge commit you just made;
   - the **Release** run for that merge is green. If it failed saying the tag already exists on a
     different commit, delete that tag and approve nothing for it.
7. `release.yml` makes the tag with the run's own token (ADR-0054), and **Restrict creations**
   applies to it. Keep **Restrict creations** ticked and add the GitHub Actions app to the ruleset's
   bypass list (the exact name in the list may vary), so only you and the release run can make a `v*`
   tag; keep **Restrict updates** and **Restrict deletions**. If GitHub offers no such bypass, untick
   **Restrict creations** as a fallback: that is safe only because of items 5 and 6. Without item 5
   `release.yml` refuses to tag (it reads the rule through the API; if that read is denied it refuses
   too, and you tag and publish by hand as in [Releasing](releasing.md)). Do not enable automatic
   tagging without it.

## 5. Create the four secrets and one variable

Go to **Settings › Secrets and variables › Actions**. On the **Secrets** tab, select **Manage
environment secrets**, then `android-release`, then **Add environment secret** for each:

| Secret name | Value |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | the whole contents of `budget-owl-release.jks.b64` (one line) |
| `ANDROID_KEYSTORE_PASSWORD` | the password from step 1 |
| `ANDROID_KEY_ALIAS` | `budget-owl` |
| `ANDROID_KEY_PASSWORD` | the same password again (step 1: PKCS12 has one) |

The `gh` CLI does the same without the clipboard, and prompts for each value so it stays out of
your shell history:

```bash
gh secret set ANDROID_KEYSTORE_BASE64 --env android-release < budget-owl-release.jks.b64
gh secret set ANDROID_KEYSTORE_PASSWORD --env android-release
gh secret set ANDROID_KEY_ALIAS --env android-release
gh secret set ANDROID_KEY_PASSWORD --env android-release
```

Then delete the base64 copy: `rm budget-owl-release.jks.b64`. **Keep `budget-owl-release.jks` for
now**: step 6 reads the fingerprint from it, and deletes it after. GitHub never shows a secret
again, so the password manager is the only place you can read it later.

The workflow also works with the same four names as **repository** secrets (the **Repository
secrets** section of the same page). Don't: every workflow on every branch can read those.

## 6. Record the certificate fingerprint

The fingerprint is public (it is in every APK), and writing it down is what lets anyone check that
an APK is yours.

```bash
keytool -list -v -keystore budget-owl-release.jks -alias budget-owl
```

It asks for the password. Under **Certificate fingerprints**, copy the line starting `SHA256:`.

1. In **Settings › Secrets and variables › Actions**, on the **Variables** tab, select **New
   repository variable**. Name it `ANDROID_CERT_SHA256` and paste the fingerprint (colons and case
   don't matter). The workflow refuses to attach an APK signed by any other certificate, so a wrong
   keystore in the secrets fails the build instead of shipping.
2. Put the fingerprint in the [Release certificate](#release-certificate) table above, in a pull
   request, and in the password manager entry.
3. Now, with the backup from step 2 tested and the fingerprint recorded, delete the working copy:
   `rm budget-owl-release.jks`. From here on, the key exists only in the GitHub secrets and your
   backups.

## 7. Release

Agents prepare the release change (`VERSION`, the build number, `CHANGELOG.md`, the goldens) as in
[Releasing](releasing.md); they never tag or publish. You merge the release pull request, and that
is all: a push of a changed `VERSION` to `main` starts **Release** (`.github/workflows/release.yml`),
which tags the merge commit `v<version>`, publishes the Release with that version's `CHANGELOG.md`
section as its notes (not a pre-release: Obtainium skips them) and starts **Release APK**
(`.github/workflows/release-apk.yml`) on the tag, under **Actions**. The first does nothing unless
you made the push, in this repository, with a plain `X.Y.Z`, agreeing copies, a dated CHANGELOG
section and no existing tag.

To publish by hand instead (a failed **Release** run that already made the tag), go to **Releases ›
Draft a new release**, choose the tag, set the title to `Nightjar Budget 0.10.0`, paste that version's
section of `CHANGELOG.md` as the notes (`tools/release-notes.sh 0.10.0` prints it), leave **Set as a
pre-release** unticked, and select **Publish release**; that starts **Release APK** too.

**Release APK** refuses to build unless the repository is `ajcuddeback/budget-app`, the run is on a tag
that is exactly `v` plus `VERSION` and on `main`, `mobile/pubspec.yaml` carries the same version,
and the Release was published by you (or, for the run **Release** starts, by `github-actions[bot]`;
that run must also be started by you or that bot). These checks are defence in depth: the gate is
your approval of the run, after the checklist in step 4. It then builds with the pinned Flutter, signs with
the key, checks the signature, certificate and version, and attaches two files to the Release:

- `nightjar-0.10.0.apk`
- `nightjar-0.10.0.apk.sha256`

(Releases before 0.10.0 have `budget-owl-<version>.apk` instead.)

The run waits for your approval first (**Review deployments** on the run), then takes about fifteen
minutes. Its summary page shows the certificate SHA-256 it found.

**If it fails**, the log says which check refused. Fix the cause, then **Re-run all jobs** on that
run. It never replaces an APK already attached to the Release: if one is there and must change, delete
it from the Release page first, and say why in the notes.

## 8. Check what Obtainium installs

Download both files from the Release, then, with the Android SDK's build tools:

```bash
sha256sum --check nightjar-0.10.0.apk.sha256
apksigner verify --print-certs nightjar-0.10.0.apk
```

The first says `OK`. The second prints `Signer #1 certificate SHA-256 digest:` (build-tools 37 and later: `V2 Signer: certificate SHA-256 digest:`), which must be the
fingerprint in the [Release certificate](#release-certificate) table. The run's log also prints
the APK's `package: name=`, which must be `app.nightjar.night_jar`. After the first install,
Android itself refuses any update signed by another key.

## 9. The one-time reinstall (0.5.0)

Every APK before 0.5.0 was signed with the debug key of whichever computer built it, so the first
signed release cannot install over it. **Once**, on each Android phone:

1. In Budget Owl, select **More**, then **Sign out**. That ends the phone's sign-in on the server.
2. Uninstall Budget Owl. Android erases what the app kept on the phone: its cached copy of the
   household and its saved sign-in. Nothing on the server changes.
3. Install it with Obtainium, as the user guide's
   [phone page](../../userguide/features/use-budget-owl-on-your-phone.md#on-android) says.
4. Connect to the server and sign in again.

If a phone was uninstalled without signing out first, sign its old entry out from **Devices** on the
web. The 0.5.0 notes in `CHANGELOG.md` (**Upgrading**) say this for everyone else.

A phone that has an APK you built yourself (`flutter build apk --release` without the key) is in the
same position: that build is signed with your computer's debug key, and the build says so with a
`WARNING` line.

## 10. Before 2027: register as a verified Android developer

Google is rolling out developer verification for Android apps installed from outside the Play
Store, country by country; it is due to reach the United States in 2027. Once it applies, a phone may
refuse or warn about an app whose developer and package are not registered. **Before 2027**:

1. Register as a verified developer, following Google's current instructions at
   <https://developer.android.com/developer-verification>. **Done** (a limited-distribution
   account).
2. Register the package with the release certificate's SHA-256 from the table above. Google may ask
   you to prove you hold the key by signing a small file or APK with it: do that on your own
   computer from the backup, never in CI. Google refused `app.budgetowl.budget_owl` ("already
   seen"), so `app.nightjar.night_jar` was registered instead, with the same certificate, in
   December 2026 (ADR-0091). **In Review** at Google as of 2026-12-29.
3. When Google accepts it, put the date in the [Release certificate](#release-certificate) table,
   and in `CHANGELOG.md` if anything changes for phones. If Google refuses it too, stop and decide
   before the next release: an APK that cannot be registered may be refused by phones in 2027.

## 11. The one-time move to Nightjar (0.10.0)

0.10.0 is the first release with the new package, so it cannot install over Budget Owl: Android and
Obtainium both treat it as a different app. Obtainium checks the package of each APK it downloads
against the app it is tracking, so the existing **Budget Owl** entry fails on 0.10.0 with
*"Downloaded package ID does not match existing app ID"* and never updates again. That is by design
(it stops a release from swapping in a different app), so the switch is to track Nightjar as a new
app. **Once**, on each Android phone:

1. In Obtainium, add the same repository address again as a new app. Obtainium downloads 0.10.0,
   reads its package, and adds **Nightjar** beside Budget Owl. Install it.
2. Open Nightjar, connect to the same server and sign in. Nothing on the server changes; the phone's
   own choices (theme, card reminders, **Leave it** answers) start fresh (`mobile-app.md`, *App
   identity*).
3. In Budget Owl, select **More**, then **Sign out**, so its sign-in ends on the server and its card
   reminders are cancelled. Then uninstall Budget Owl, and remove it from Obtainium.

Each release from 0.10.0 on carries only `nightjar-<version>.apk`: a release with both APKs would make
Obtainium ask which to install. The household's steps are
[Move to the Nightjar app](../../userguide/features/move-to-the-nightjar-app.md). A phone that was
uninstalled without signing out first is signed out from **Devices** on the web.

## If the key is lost or leaked

- **Lost** (no backup works): make a new key with steps 1 to 6. Every phone then goes through step 9
  again. Put that in the next release's **Upgrading** notes.
- **Leaked** (the file and password may be in someone else's hands): delete the four secrets at
  once so no further build uses them, then make a new key as above. Phones that already have the app
  keep trusting the old key, so tell your household not to install a Nightjar APK from anywhere
  but Obtainium until every phone has reinstalled from the new one.
