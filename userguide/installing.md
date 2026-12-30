# Installing Nightjar Budget

Nightjar Budget runs on your own hardware. You will need a machine that stays on — a home server, a
NAS, a mini PC, a VPS — with Docker installed.

You do not need to be an expert. If you have run anything with Docker Compose before, this will
be familiar; if you have not, the steps below are meant to be followable anyway.

**On Proxmox?** [Run it on Proxmox](run-it-on-proxmox.md) has a script that makes the VM and does
sections 1 and 2 for you. Come back here for section 3 onwards.

## 1. What you need

- **Linux with Docker Engine and the Docker Compose plugin.** Check both with:

  ```bash
  docker --version
  docker compose version
  ```

  You need `docker compose` (with a space), which is version 2 or later. Nightjar Budget has been
  tested on Docker 26.1.5 with Compose 2.26.1, which is what Debian 13 installs from its own
  packages (`apt install docker.io docker-cli docker-compose docker-buildx`), and on Compose
  5.6.1. The older `docker-compose` (with a dash, version 1) does not work.
- **git**, to get Nightjar and to update it later.
- **Memory.** Running, Nightjar uses about 600 MB: we measured about 490 MB for the app, 77 MB
  for the database and 5 MB for the web server. Building it the first time needs more, because
  it compiles the app on your machine. Give it **4 GB** if you can. 2 GB is enough once it is
  built.
- **Disk.** About 1 GB for the three images, and up to 2 GB more that Docker keeps from the build
  (`docker builder prune` frees that afterwards). A new database is 65 MB, and a backup of a
  household with a few accounts is under 1 MB. **Allow 10 GB free; 20 GB is comfortable.**
- **Somewhere else to keep backups**: a NAS share, a USB disk, another machine. Section 5 is about
  this. Decide now, because a backup on the same disk as the database is lost with it.
- **Whether anyone will use it from outside this machine.** As installed it answers only on the
  machine itself. For anything else, including the phone app, you will give it an HTTPS
  address (section 4).
- **A firewall, if other machines share this server's network and `docker --version` says less
  than 28.** Those versions of Docker pass on a packet that another machine on the same network
  addresses to `127.0.0.1`, so "answers only on the machine itself" is not quite true. The
  firewall in `deploy/proxmox/bootstrap-vm.sh` (its `prerouting` part) stops that, and works on
  any Debian or Ubuntu machine with `nftables`. [Run it on Proxmox](run-it-on-proxmox.md) sets it
  up for you.

## 2. Get it running

1. Get Nightjar Budget.

   ```bash
   git clone https://github.com/ajcuddeback/budget-app.git budget-owl
   cd budget-owl
   ```

   Every command from here on runs in this `budget-owl` folder.

2. Make your settings file, readable only by you.

   ```bash
   cp .env.example .env
   chmod 600 .env
   ```

3. Make two passwords, one for each line below.

   ```bash
   openssl rand -base64 32
   openssl rand -base64 32
   ```

   Each prints a long random password, like `q3Vx…` (yours will differ).

4. Open `.env` in an editor and set these three lines, pasting one password into each
   `PASSWORD` line:

   ```bash
   DB_PASSWORD=<the first password>
   DB_APP_USER=budgetowl_app
   DB_APP_PASSWORD=<the second password>
   ```

   **Set `DB_APP_USER` and `DB_APP_PASSWORD` together, or neither.** With only the password set,
   the app fails every start with `password authentication failed for user "budgetowl"`.

   **Keep a copy of `.env` in your password manager.** You do not need it to restore a backup,
   but it is the only copy of the passwords for this install.

5. Build Nightjar Budget. This takes several minutes the first time.

   ```bash
   docker compose build
   ```

   It finishes with lines saying the `api` and `web` images were built.

   Nightjar's own images are not published for download yet, so `docker compose pull` fails
   for them; build instead.

6. Start it.

   ```bash
   docker compose up -d
   ```

7. Check that it is running.

   ```bash
   docker compose ps --format '{{.Service}}   {{.Status}}'
   ```

   After about a minute, all three services say `Up` and `(healthy)`:

   ```
   api   Up About a minute (healthy)
   db    Up About a minute (healthy)
   web   Up About a minute (healthy)
   ```

   If `api` says `Restarting`, see [Things that commonly go wrong](#things-that-commonly-go-wrong).

8. Open `http://localhost:8080` in a browser on the same machine.

   You see **Set up Nightjar Budget**. Continue with section 3.

### Turn on bank connections

[Bank connections](features/connect-your-bank.md) are off until you turn them on in **Admin**. See
[Turn on bank connections](features/turn-on-bank-connections.md). There's nothing to add to `.env`:
the first time Nightjar Budget starts, it makes a secret key that locks each bank connection away, and
keeps it in a storage area of its own (the `budgetowl-keys` volume). Reminders on your phone use
the same key.

- **An install whose `.env` already has `BUDGETOWL_CONNECTIONS_KEY`** keeps using it. Leave it
  there: removing it, or changing it, makes every bank connection stop until you put it back.
- Your server must be able to reach SimpleFIN itself, on port 443, without a proxy.

#### Keep a copy of the bank connections key

**Backups don't include the key, on purpose**: a stolen backup then can't read anyone's bank
access. `docker compose down -v` deletes it along with the database. If you ever move Nightjar Budget
to a new machine, either reconnect each bank there, or keep a copy of the key in your password
manager now:

```bash
docker compose exec api cat /var/lib/budgetowl/keys/connections.key
```

On the new machine, put it in `.env` as `BUDGETOWL_CONNECTIONS_KEY=<the key>` before the first
`docker compose up -d`. If your key is in `.env` already, the copy of `.env` you keep is enough.

#### Change the bank connections key

Make a new key with `openssl rand -base64 32`. Put it in `.env` as `BUDGETOWL_CONNECTIONS_KEY`, put
the old one (from `.env`, or from the command above) in `BUDGETOWL_CONNECTIONS_KEY_PREVIOUS`, then
run `docker compose up -d`. Each connection is moved to the new key as the server starts. From then on
the new key must stay in `.env`.

### The settings in `.env`

You only need the three lines in step 4. Everything else has a default that is right for most
installs.

| Setting               | Default         | What it is                                                                                                                                                                  |
| --------------------- | --------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `DB_PASSWORD`         | _none_          | **Required.** The password of the database's owner. Nightjar Budget will not start without it                                                                                    |
| `DB_APP_USER`         | `budgetowl_app` | The name the app signs in to the database with. Set it together with `DB_APP_PASSWORD`                                                                                      |
| `DB_APP_PASSWORD`     | _none_          | Strongly recommended. With it, the running app uses a database login that can read and write your data but cannot change or empty the tables. Without it, the app uses the owner's |
| `WEB_PORT`            | `8080`          | The port Nightjar Budget answers on                                                                                                                                              |
| `BIND_ADDRESS`        | `127.0.0.1`     | The address it answers on. Leave it: `127.0.0.1` means this machine only. Give it an HTTPS address instead (section 4)                                                      |
| `DB_NAME`, `DB_USER`  | `budgetowl`     | The database's name and its owner's name. Leave them                                                                                                                         |
| `BUDGET_OWL_VERSION`  | `latest`        | The name your built images are tagged with. Leave it                                                                                                                         |

`DB_APP_USER` and `DB_APP_PASSWORD` only take effect on a **new** database. If you add them to an
install that is already running, also run these once:

```bash
docker compose up -d db
docker compose exec db /docker-entrypoint-initdb.d/10-create-app-role.sh
docker compose up -d
```

Other settings you may read about, such as `SESSION_COOKIE_SECURE`, are not passed to the app by
`docker-compose.yml`. Setting them in `.env` changes nothing.

## 3. Create the first account

Open Nightjar in a web browser at the address of your server. A new instance shows **Set up
Nightjar Budget**.

1. Fill in **Your name**, **Email address**, **Password** (at least 12 characters) and **Household
   name**.

2. Select **Create account**.

   You are signed in and land on the **Household** screen. Your account is the **owner** of a new
   household.

![The Set up Nightjar Budget screen with an empty form and a notice that you will be able to see everything anyone in your household records.](images/create-your-account--setup-form.png)

**You are now the person who runs this instance, and you can see everything.** Every transaction,
every balance and every note anyone in your household records is stored on your server, and you
can see all of it. Nightjar Budget does not hide it from you. Anyone you invite is told this before
they join; it is worth telling them yourself too.

This screen only appears on a new instance. After the first account exists, everyone else joins
by invitation: see [Invite someone to your household](features/invite-someone.md). The full
walkthrough is in [Create your account and household](features/create-your-account.md).

## 4. Reach it from your phone

The Nightjar Budget phone app connects only over `https://`, with a certificate the phone trusts. As
installed, your server answers only at `http://localhost:8080` on the machine itself, so give it an
HTTPS address first: [Give your server an HTTPS address](give-your-server-an-https-address.md)
covers three ways, from a Tailscale name to your own certificate authority.

Then make the app for your household's phones and help them connect:
[Use Nightjar Budget on your phone](features/use-nightjar-on-your-phone.md), whose last section is
for you.

## 5. Back it up

Nobody else has a copy of your data. If this machine's disk dies and you have no backup, every
transaction your household has recorded is gone.

**A backup holds everything**: every account, every transaction, every note, who is in your
household, and the settings for signing in. Treat the file like the paper statements from every
account you have, all in one envelope.

### What to back up

The database, which `deploy/backup.sh` saves as a single file. Nothing else in Nightjar Budget holds
your data: a bank statement you import is read and then thrown away, never stored.

You do **not** need `.env` to restore. A restore onto a new install with new passwords works. Keep
a copy of `.env` in your password manager anyway (section 2).

### Take a backup

1. Choose a folder that is **not on the same disk as Nightjar Budget**: a NAS share or a USB disk
   mounted on this machine, for example `/mnt/backups/budgetowl`.

2. Run:

   ```bash
   deploy/backup.sh --out /mnt/backups/budgetowl
   ```

   The first time, it makes this server's **signing key** and prints its public half:

   ```
   Made this server's backup-signing key: /home/you/.config/budgetowl/backup-signing-key
   Keep this line in your password manager, next to your age key. A restore on a new
   server needs it (restore.sh --signers):
     budgetowl-backup namespaces="budgetowl-backup" ssh-ed25519 AAAAC3Nz…
   ```

   **Copy that whole `budgetowl-backup namespaces=…` line into your password manager now.**
   Section "Restore from a backup" explains why.

   Then, every time:

   ```
   Backing up to /mnt/backups/budgetowl/budgetowl-20261128T031702Z-2e1391f-schema20.dump
   Done: 168K, schema version 20, signed, checksum in budgetowl-20261128T031702Z-2e1391f-schema20.dump.sha256
   Not encrypted. Anyone who can read this file can read every transaction in it.
   ```

   The name says when it was taken (in UTC), which version of Nightjar Budget took it, and which
   version of the database it holds. Beside it are three small files; keep all four together:

   | File      | What it is for                                                                                      |
   | --------- | --------------------------------------------------------------------------------------------------- |
   | `.sig`    | proves **this server** made the backup. A restore refuses a backup without one                      |
   | `.sha256` | shows the backup has not been damaged                                                               |
   | `.meta`   | says which install it came from, so old backups are only cleared away by the install that made them |

   Every file can be read by your user only.

### Why backups are signed

Restoring a backup runs what is inside it with full control of the database. Someone who can
write to your backup folder (another computer on your network that can reach the NAS share, say)
could put a file of their own there. It could make them an account with a password they know.

A checksum does not stop that: they can write the checksum too. Encryption does not stop it
either: your age **public** key is public, and anyone can encrypt a file to it. The signature can
only be made with the signing key, which never leaves this server. So restore refuses any backup
this server did not sign:

```
error: BAD SIGNATURE: … was not signed by a server in …, or has been changed since. Nothing was
       restored, and nothing was changed.
```

**Keep the signing key off the backup folder.** It lives in `~/.config/budgetowl/` (or, on the
VM from [Run it on Proxmox](run-it-on-proxmox.md), in `/etc/budgetowl/`), readable by you only.
`backup.sh` refuses to write into a folder that holds any private key.

### Keep the backup folder to yourself

The script refuses a folder that other people on the machine can write to, **or that sits inside
one they can write to**. Otherwise they could move your backups aside and put their own in their
place.

The same goes for who **owns** them. The backup folder, and every folder above it, must belong to
`root` or to you, as SSH insists for your `.ssh` folder. Whoever owns a folder can change its
permissions back at any time.

On a **NAS share** (NFS or SMB), those permissions are the NAS's to enforce, and the script warns
you:

- limit the share to this server's address only;
- make the share's files appear as yours (`ls -ld` on the mounted folder shows your name). On an
  NFS export that squashes everyone to one user, set `anonuid` and `anongid` to your numbers
  (`id -u`, `id -g`). Some NAS systems, Synology among them, show one of the NAS's own users as
  the owner, whatever you set on the server. On Synology, the share's NFS permission rule has a
  **Squash** setting that decides this; set it so your server's files map to a NAS user with your
  numbers, then remount. Menu names differ between versions, so check your NAS's own help. Then
  check with `ls -ldn` that the numbers match `id -u`;
- and encrypt the backups (next section).

### Encrypt your backups

Do this if the backups go anywhere other people could reach: a shared NAS, a USB disk that could
be lost, a cloud folder.

1. **On a different machine from the server** (your own laptop, say), install `age` and make a key:

   ```bash
   age-keygen -o budgetowl-backup-key.txt
   ```

   It prints a line starting `Public key: age1…`. That public key is safe to put anywhere.

2. Put `budgetowl-backup-key.txt` somewhere safe and **not on the server or the backup disk**: a
   password manager, or a USB stick in a drawer. Anyone with this file can read every backup.
   Without it, **nobody can, including you**. Lose it and the encrypted backups are useless.

3. On the server, install `age` (`sudo apt install age`) and back up to the public key:

   ```bash
   deploy/backup.sh --out /mnt/backups/budgetowl --age-recipient age1…
   ```

   The backup ends in `.dump.age`. The unencrypted copy is never written to disk.

Once a folder holds encrypted backups, `backup.sh` refuses to add an unencrypted one there. This
usually means a setting was forgotten; `--allow-plaintext` overrides it if you really mean it.
If you use gpg instead, `--gpg-recipient` takes a key from your keyring.

**Make every backup use your settings.** Put them in `/etc/budgetowl/backup.env`, which the nightly
backup, `deploy/restore.sh` and `deploy/upgrade.sh` all read. Then the safety backups taken
before a restore or an upgrade are encrypted too:

```bash
sudo mkdir -p /etc/budgetowl
sudo tee /etc/budgetowl/backup.env >/dev/null <<'EOF'
BACKUP_DIR=/mnt/backups/budgetowl
BACKUP_AGE_RECIPIENT=age1…
BACKUP_KEEP=14
BACKUP_KEEP_WEEKLY=8
BACKUP_KEEP_MONTHLY=12
EOF
```

Only public keys and folder names go in that file, never a private key or a password. Because it
decides how every backup is made, it must belong to `root` (as above) or to you, and nobody else
may be able to change it; otherwise the scripts refuse to run. To switch a setting off for one
run, set it empty: `BACKUP_AGE_RECIPIENT= deploy/backup.sh …` really does mean "no
encryption" this time.

### Back up every night

As your own user (who must be in the `docker` group), make these two files, changing `/home/you/budget-owl`
and `you` to yours.

`/etc/systemd/system/budgetowl-backup.service`:

```ini
[Unit]
Description=Nightjar Budget database backup
Wants=docker.service
After=docker.service

[Service]
Type=oneshot
User=you
WorkingDirectory=/home/you/budget-owl
EnvironmentFile=/etc/budgetowl/backup.env
ExecStart=/home/you/budget-owl/deploy/backup.sh
UMask=0077
NoNewPrivileges=yes
PrivateTmp=yes
```

`/etc/systemd/system/budgetowl-backup.timer`:

```ini
[Unit]
Description=Nightly Nightjar Budget database backup

[Timer]
OnCalendar=*-*-* 03:17:00
RandomizedDelaySec=20m
Persistent=true

[Install]
WantedBy=timers.target
```

Then turn it on:

```bash
sudo systemctl daemon-reload
sudo systemctl enable --now budgetowl-backup.timer
systemctl list-timers budgetowl-backup.timer      # shows when it runs next
```

**Check that it worked**, the morning after, and whenever you change anything:

```bash
systemctl status budgetowl-backup          # "status=0/SUCCESS" was the last run; anything else failed
journalctl -u budgetowl-backup -n 50       # what the last runs printed, including why one failed
```

A failed run says why on its last `error:` line. A run that refused to write somewhere unsafe
fails on purpose; read the message rather than loosening it. A backup that fails quietly every
night is the worst kind, so look now and then even when nothing seems wrong.

The `BACKUP_KEEP` settings above keep:

- the newest 14 nightly backups;
- the newest backup from each of the last 8 weeks;
- the newest backup from each of the last 12 months.

Older nightly backups **of this install** are deleted. Only backups this server signed are
counted or deleted. Anything else in the folder is left exactly where it is:

- the backups taken before an upgrade or a restore;
- another install's backups;
- files it cannot vouch for, or whose names carry an impossible or future date.

To turn rotation off, leave `BACKUP_KEEP` out. `--keep 0` is refused, because it would mean
"delete every nightly backup but tonight's".

It also deletes nothing at all after a backup of a new install with nobody in it, or when the
newest backup already in the folder came from a different install. That way, a freshly rebuilt
server that finds your old backups does not clear them away. Even so, **restore first**, and only
then point the nightly backup at the old folder (or turn the timer off until you have):

```bash
sudo systemctl disable --now budgetowl-backup.timer
```

If you prefer cron, this line in `crontab -e` does the same as the timer:

```
17 3 * * * cd /home/you/budget-owl && deploy/backup.sh --out /mnt/backups/budgetowl --keep 14 --keep-weekly 8 --keep-monthly 12 >/dev/null
```

### See that it ran

After each good backup, `deploy/backup.sh` leaves a short note in `deploy/status/last-backup`:
when the backup finished, its size, whether it's encrypted, and how much room the database's disk
and the backup folder's disk had. The note names no folder and holds no key. Nightjar Budget reads it
and shows it under **Admin**, **System health**, with a reminder if the last backup is more than 2
days old or a disk is nearly full. A backup that fails leaves a note too, saying when and at which
step (never the error itself), so System health tells you the next time you look rather than two
days later. The next good backup clears it. See [Check your server's health](features/check-your-servers-health.md).

### Restore from a backup

**On a new machine** (the old one died):

1. Do section 1 and section 2 up to step 5. Install and build, but **do not start it**.

2. Start only the database:

   ```bash
   docker compose up -d db
   ```

3. This new machine has a new signing key, so it does not yet trust the old one's backups. Put
   the old server's line from your password manager into a file:

   ```bash
   nano ~/old-server.allowed_signers      # paste the budgetowl-backup namespaces=… line, save
   ```

4. Restore, with the backup's `.sig` and `.sha256` files beside it:

   ```bash
   deploy/restore.sh /mnt/backups/budgetowl/budgetowl-20261128T031702Z-2e1391f-schema20.dump \
     --signers ~/old-server.allowed_signers
   ```

   For an encrypted backup, add `--age-identity` and the key. It is read once, at the start, so
   you can give it straight from a USB stick and put the stick away:

   ```bash
   --age-identity <(cat /media/usb/budgetowl-backup-key.txt)
   ```

   Keep that file in your home folder, on this machine's own disk, not in the backup folder or
   on a network share. It decides whose backups are trusted, so restore refuses a signers file
   in any of these cases:
   - it sits beside the backups;
   - it is on NFS or SMB, where anyone can claim to own a file;
   - anyone else can change it, or the folders it is in.

   If you run restore as `root` by mistake, it says so and tells you to run it as yourself.

   You see:

   ```
   Signature good: made by a server in /home/you/old-server.allowed_signers.
   Checksum matches.
   Made at 2026-11-28 03:17:02 UTC (from inside the backup).
   Restoring into a scratch database...
   The backup holds schema 20: 1 people, 1 household, 2 accounts, 0 transactions.
   ADR-0030: role 'budgetowl_app' is ready; it can read and write rows and cannot change the schema.
   Restored: 1 people, 1 household, 2 accounts, 0 transactions.
   Everybody signs in again, on the web and on phones. Then check Devices for anything unexpected.
   Starting Nightjar Budget...
   Nightjar Budget is running on the restored data.
   ```

5. Open Nightjar and sign in with the email and password you had before. **Everyone signs in
   again, on the web and in the phone app.** Then open **Devices** and check that it lists only
   devices you recognise. Invitations that had not been accepted yet are not restored: send them
   again.

6. If you copied the age key onto this machine, delete it now. It should not live on the server.

**On the same machine**, the signing key is still here, so you need neither the line nor
`--signers`.

**Over an install that has data in it**, restore refuses:

```
error: the database already has Nightjar Budget in it (32 tables). Restoring would replace
       everything in it. Nothing was changed.
```

If replacing everything is what you want, add `--replace`. Restore then saves what is there now as
a safety backup (its name ends `-pre-restore.dump`, encrypted like the backup you are restoring)
before it replaces anything. This also applies to a new install that you started once by
mistake: `--replace` is safe there.

**A restore never half-happens.** It first copies the backup, once, into a private folder on
this machine, and from then on reads only that copy. A NAS cannot show it one file while it is
checking and another while it is restoring. For an unencrypted backup that copy is unencrypted,
on this machine's own disk, beside the database it is about to become. It is deleted when the
restore ends. It then checks, in this order:

1. that the backup is signed by a server you trust;
2. that it is not damaged:

   ```
   error: CHECKSUM MISMATCH: … is not the file its checksum was made from.
   ```

3. that the date it was made, which is inside the signed backup, matches the date in its file
   name. The name is not signed, so an old backup renamed to look like last night's is refused:

   ```
   error: the backup was made at 2026-11-20 03:17:02 UTC, but its name says 2026-11-28 …
   ```

   If you renamed it yourself, `--accept-date-mismatch` restores it anyway;
4. that it is not from a **newer** version of Nightjar Budget than the one installed (see section 6).

It then restores into a separate database. It swaps that in only once the restore has finished
and been checked. Your old data is kept until Nightjar Budget is running healthily on the restored
data. If anything fails before then, your current data is untouched and Nightjar starts again
on it. If anything goes wrong after the swap, restore prints the exact commands to go back.

**A backup from before backups were signed** has no `.sig` file. If you made it yourself and
nobody else could have changed it, `--allow-unsigned` restores it, after a warning that says
plainly what that means.

### Test your backups

A backup you have never restored is a hope. Once a month, or after you change anything about
backups:

1. Restore the newest backup into a separate copy, beside your real one:

   ```bash
   deploy/test-restore.sh /mnt/backups/budgetowl/<newest>.dump
   ```

   Your real Nightjar Budget keeps running. The copy has passwords of its own and answers at
   `http://localhost:8481`. It checks the signature exactly as a real restore does.

2. Open `http://localhost:8481`. Sign in, and check that your accounts and last week's
   transactions are there.

3. Remove the copy:

   ```bash
   deploy/test-restore.sh --clean
   ```

   You see `The test copy and its database are gone. Your real instance was not touched.`
## 5b. Run the instance

Nightjar Budget keeps one screen for the person who runs the server: **Admin**, a tab of
**Settings** in the menu on the left. It appears only for the account that completed **Set up Nightjar Budget**, and
it covers three things:

- **This instance** — the version running, when the server was set up, who looks after it, and how
  many accounts exist. A version such as `0.2.0+1a2b3c4` is a build from between two releases:
  0.2.0 plus later changes, up to commit `1a2b3c4`.
- **Signing in** — whether anyone may create an account, whether people sign in with an email
  address and a password, and whether they can sign in through a provider you already run.
- **Accounts** — everybody who can sign in. Read-only: suspending or removing an account is not
  something this screen does.

Nothing else an operator does lives in the app. Backups, upgrades, logs and the database are all
done on the machine, because the machine is yours.

Full steps: [See who can sign in to your server](features/see-who-can-sign-in.md) and
[Choose how people sign in](features/choose-how-people-sign-in.md).

**Two things on that screen surprise people, so they are worth knowing before you meet them.**
Email and password sign-in cannot be switched off until somebody has actually signed in through
your own provider — proving the new way in before hiding the old one is what stops you being
locked out. And replacing the client secret for that provider switches email and password sign-in
back on, because a credential nobody has used yet is a credential nobody has proved.

## 6. Keep it up to date

A new version of Nightjar Budget arrives as new code in the repository you cloned. You build it on
your machine, because Nightjar's images are not published for download yet.

### What happens to your data in an upgrade

When the new version starts, it updates the database to match, one step at a time. Each step
either finishes completely or is undone. The app only reports itself healthy once every step has
finished.

These steps only go forwards. An older version of Nightjar Budget cannot use a database that a newer
one has updated. **That is why you always back up first, and why going back always means
restoring that backup.**

### Upgrade

1. Run:

   ```bash
   deploy/upgrade.sh --backup-dir /mnt/backups/budgetowl
   ```

   If you made `/etc/budgetowl/backup.env` (section 5), `deploy/upgrade.sh` on its own is
   enough: it takes the folder, the encryption and the signing key from there. Otherwise add
   `--age-recipient age1…` if you encrypt your backups.

   First it checks there is room: at least 5 GB free on the disk Docker uses and on the backup
   folder's disk. Then it backs up (and stops if the backup fails), fetches the new code, builds
   it, starts it, and waits until it is healthy. Once the new version is healthy, and after it
   has shown you how to go back, it removes the old build files and images that the build
   replaced, and says how much space that freed. Add `--no-prune` to keep them. When it finishes
   you see something like this (here there was no new version yet, so the before and after
   match):

   ```
   Upgraded: 2e1391f (schema 20) -> 2e1391f (schema 20).
   Pre-upgrade backup: /mnt/backups/budgetowl/budgetowl-…-schema20-pre-upgrade.dump

   To go back to the version you had (commit 2e1391f, schema 20):
     git checkout 2e1391f
     docker compose build
     deploy/restore.sh --replace /mnt/backups/budgetowl/budgetowl-…-schema20-pre-upgrade.dump

   Cleaning up what the build left behind...
     old budget-owl images: reclaimed 1.2GB
     build cache: reclaimed 18.4GB (up to 2gb of the newest is kept, for faster builds)
   ```

   Keep those three lines until you are sure the new version is working.

   When the upgrade brought something new, it also prints what changed since the version you
   had, from `CHANGELOG.md` in your copy of the code. Read its **Upgrading** part: it says if you
   need to do anything, such as upgrading the server before you install a new phone app.

2. Open Nightjar and check that your data is there.

To move to a particular version rather than the newest, add `--ref` and the version's name, for
example `--ref v0.2.0`. If you would rather do each step yourself, this is what the script does:

```bash
deploy/backup.sh --out /mnt/backups/budgetowl --label pre-upgrade
git pull --ff-only
docker compose build --pull     # Admin then shows the version without the commit
docker compose pull db
docker compose up -d
docker compose ps --format '{{.Service}}   {{.Status}}'    # wait for api (healthy)
# once api is healthy, free the space the build used. Put in your project's name:
# `docker compose ls` shows it in its NAME column.
docker image prune --filter label=com.docker.compose.project=<your project's name>
docker builder prune
```

### If an upgrade goes wrong

If the app does not become healthy, `deploy/upgrade.sh` says so and prints the same three lines.
See why with:

```bash
docker compose logs api | tail -50
```

To go back, run the three lines it printed, **all three, in that order**. They put back the code
you had, build it, and restore the backup taken just before the upgrade. Anything recorded after
the upgrade is lost, so go back promptly.

Do not check out the old code alone. The old version may start on the updated database
without complaint and then misbehave, and nothing tells you.

If `deploy/upgrade.sh` stops with `BCRYPT_STRENGTH is below 12`, someone set a lower
password-hashing strength for your server, and Nightjar Budget no longer starts with one. The version
you have keeps running. Remove the `BCRYPT_STRENGTH` line from `docker-compose.override.yml` (or
wherever it was added), then run the upgrade again, adding `--no-pull` if the message says the new
code is already checked out. Everyone's password keeps working, and each one is stored at the
stronger setting the next time that person signs in.

If `deploy/upgrade.sh` stops with `not enough free disk space`, nothing was upgraded, and the
version you have keeps running. It says which disk is short, how much is free and how much it
needs. It may already have cleared Docker's build files, which only make builds faster. To make more
room:

- Run `docker system df` to see what Docker is using.
- Run the `docker image prune --filter label=…` line it prints. This removes old Nightjar images
  that nothing uses.
- Move old backups, or other files you no longer need, off that disk.

**Never remove a Docker volume:** your database is in one. Then run the upgrade again.

`deploy/restore.sh` refuses to restore a backup that a newer version made:

```
error: this backup was made by a NEWER Nightjar Budget (schema 21); the version here only
       knows up to schema 20.
```

If you see this, check out the version that made the backup first. Its commit is in the backup's
file name.

### Keep the machine up to date too

Nightjar's upgrades do not update Docker or the operating system. On Debian or Ubuntu, turn on
automatic security updates with `sudo apt install unattended-upgrades`. Each upgrade fetches the
newest patch release of PostgreSQL 16 (`docker compose pull db`) and of the images Nightjar Budget is
built on (`docker compose build --pull`).

## Things that commonly go wrong

### Nobody can sign in

If you switched Nightjar Budget over to your own login provider and that provider has since stopped
working, the sign-in page has nothing left to offer you. The way back in doesn't need a browser.

On the machine running Nightjar Budget, from the folder holding your `docker-compose.yml`:

```bash
deploy/restore-password-login.sh --dry-run   # see what it would change
deploy/restore-password-login.sh             # turn email and password sign-in back on
```

Then sign in with your email address and password as you did before. Your login provider is left
exactly as it was, so you can fix it and hide password sign-in again afterwards, from **Admin** in
the app.

It's safe to run when you aren't sure that's the problem: if password sign-in is already on, it
says so and changes nothing.

### The app keeps restarting: "password authentication failed"

`docker compose ps` shows `api` as `Restarting`, and `docker compose logs api` contains
`password authentication failed for user "budgetowl"`.

`.env` has `DB_APP_PASSWORD` but no `DB_APP_USER`. Add `DB_APP_USER=budgetowl_app` and run
`docker compose up -d`. If the database was created before you added either line, also run the
three commands under [The settings in `.env`](#the-settings-in-env).

### `docker compose pull` fails for `api` and `web`

Nightjar's images are not published for download yet. Build them with `docker compose build`.

### A backup or restore says the `db` service is not running

Both start it if they need to. If it will not start, `docker compose logs db` says why. The
most common reason is a disk that is full.

### Everything else

Write down what you ran and what it printed, and open an issue. Leave out your `.env` and your
backups.
