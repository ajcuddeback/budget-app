# Feature: Deployment: install, back up, restore, upgrade

- **Status:** In progress. Slice 15b. Round 2 answered the security audit ("Don't ship as is"):
  backups are signed and a restore refuses anything this server (or one the operator names) did
  not sign. Round 3 answers the re-audit: a restore reads the share once, into a private copy,
  and checks and restores only that. The Proxmox VM script is still untested on a real Proxmox
  host (see Testing notes).
- **Owner:** Repository owner
- **Last updated:** 2026-12-25 (the key volume, ADR-0077)
- **Related:** ADR-0016 (self-hosted; upgrades and backups are features), ADR-0007 (Flyway),
  ADR-0026 (the owner is the operator), ADR-0030 (the runtime cannot change the schema),
  ADR-0038 (an imported file is never stored), `docs/architecture/security-model.md`,
  `deploy/README.md`, `userguide/installing.md`, `userguide/run-it-on-proxmox.md`
- **Designs:** None. There is no screen. Everything here happens at the machine (ADR-0026, and
  [admin-console.md](admin-console.md) "Out of scope").

## Purpose

Somebody is about to put their household's whole financial history on a machine in their
cupboard. They need to install it, take backups they can trust, get the data back when the disk
dies, and move to a new version without losing a year of records. ADR-0016 calls upgrades and
backups features, not afterthoughts. This is that feature.

## User stories

- As the **operator**, I want to install Nightjar Budget from the repository with one password to
  choose, so that a first start works with nothing else configured.
- As the operator, I want to **back up** on a schedule into a folder I choose, optionally
  encrypted to a key only I hold, so that a stolen backup drive does not give away our finances.
- As the operator, I want a restore to **accept only backups my server made**, so that someone
  who can write to the backup share cannot slip their own database, users or SQL into my server.
- As the operator, I want to **restore** onto a new machine and know it worked, so that losing
  the server is a bad afternoon and not the end of our records.
- As the operator, I want a restore to **refuse** to overwrite a database that has data in it
  unless I say so explicitly, so that typing the wrong command on the wrong day does not erase it.
- As the operator, I want to **upgrade** with a backup taken first, without exception, so that a
  failed migration can always be undone.
- As the operator, I want to **roll back** an upgrade that went wrong, and be told the exact
  commands, so that I am not working out the procedure while the app is down.
- As the operator on **Proxmox**, I want one script that makes a correctly sized, locked-down
  VM that runs exactly the code I looked at, so that I do not have to remember twenty `qm` flags.

## Rules and behavior

### What is backed up

1. **The database is the only state that is backed up.** The stack has two volumes: `db-data`,
   and `budgetowl-keys`, which holds only the connections key the server makes itself (ADR-0077)
   and is **deliberately not backed up**, so a backup cannot open a bank credential or a
   notification address. The api and web containers hold nothing else: imported files are never
   stored (ADR-0038) and there is no upload directory. A backup is a `pg_dump` of the one database.
   `docker compose down -v` deletes the key with the database; after a restore onto a new machine,
   connections show *key unavailable* until the old key is put in that machine's `.env` as
   `BUDGETOWL_CONNECTIONS_KEY`, or each bank is reconnected. **The server fails closed**
   (ADR-0077): it makes a key only when nothing sealed is stored, and starts with none when its key
   opens none of the stored rows, so a missing or wrong key never leads to rows sealed under a
   second one. System health says so in one line; to start over without the old key, disconnect
   each bank and remove each notification address.
2. **`.env` is not in the backup and is not needed to restore.** Role passwords are cluster-level
   and `pg_dump` does not include them, so a restore works on a new install with a new `.env`.
   The operator keeps a copy of `.env` in a password manager because it is the only copy of the
   running instance's passwords.
3. **Sign-ins and invitations are left out**: `--exclude-table-data` for `spring_session`,
   `spring_session_attributes`, `auth_tokens` and `household_invitations`. A restored invitation
   would bring back a link revoked after the backup; membership itself (`household_members`) is
   kept. Pending invitations are sent again after a restore. A web session id is a live credential; a phone
   token row is only a hash, but restoring it would bring back a phone that was signed out (a lost
   one, say). After a restore everybody signs in again, on the web and on phones, and the guide
   says to review **Devices** afterwards.
   `instance_restore_marker` is left out too: it is one random id, so a restored database has none,
   and every bank connection reads as suspended until an owner confirms it
   ([bank-connections.md](bank-connections.md) rule 4b). A new marker is made only by connect,
   reconnect or resume, never by a check of a connection's state. A hand-made `pg_dump` or a VM snapshot does
   not have this exclusion.
4. **Everything else is in it**, including what ADR-0026 accepts the operator can read: every
   transaction, the OIDC client secret in `instance_settings` (stored in plaintext), password
   hashes, invitation token hashes, account last-four digits (ADR-0028).

### Settings, shared by every script

5. `/etc/budgetowl/backup.env` (the nightly timer's `EnvironmentFile`) is also read by
   `backup.sh`, `restore.sh` and `upgrade.sh`, so a manual, safety or pre-upgrade backup is
   encrypted and signed exactly like the nightly one. It is **parsed, never sourced**: only the
   `BACKUP_*` keys, as `KEY=value`. The environment and command-line options win, **even an
   empty variable** (`BACKUP_AGE_RECIPIENT= backup.sh …` really means no recipient). It is a
   trust anchor, so it must be owned by root or the operator and writable by nobody else;
   otherwise every script refuses to run.

### `deploy/backup.sh`

6. Runs `pg_dump --format=custom` **inside the `db` container** through `docker compose exec`, as
   the owning role, over the container's local socket. No password is read, passed or printed.
   Every `psql` has `-w`.
7. Writes to a directory the operator chooses (`--out` or `BACKUP_DIR`). Required; there is no
   default location.
8. **The folder.** `umask 077`. The folder is created `0700` if missing and resolved with
   `pwd -P`, so a symlinked `--out` is checked where it really is. The script refuses:
   - a folder that group or others can write;
   - any parent folder that group or others can write, unless it is root's and sticky (`/tmp`).
     Otherwise someone could move the backup folder aside and put their own in its place;
   - a folder, or any parent, owned by anyone but root or the operator, as sshd's `StrictModes`
     does: an owner can change the mode back whenever they like.

   It **warns** on NFS, SMB, 9p and FUSE, where mode bits are the server's to enforce, if at all.
   Files are `0600`.
9. **No private key beside the backups.** Every file under 64 KB in the folder is read,
   whatever it is called; only `*.dump`, `*.dump.age` and `*.dump.gpg` are skipped. Any of these
   refuses the backup:
   - `AGE-SECRET-KEY-`;
   - `BEGIN PGP PRIVATE KEY BLOCK`;
   - `BEGIN OPENSSH PRIVATE KEY`, which covers the signing key.

   The signing key's own folder must not be inside the backup folder.
10. The file name is `budgetowl-<UTC yyyymmddThhmmssZ>-<version>-schema<N>[-label].dump`, plus
    `.age` or `.gpg` when encrypted. Beside it:
    - `.sha256`, which detects damage;
    - `.sig`, which says who made it (rule 12);
    - `.meta` and `.meta.sig`: which backup it describes (its name **and its SHA-256**) and
      which install it came from. It is signed, because it decides what rotation may delete
      (rule 14), and signed in a namespace of its own, `budgetowl-backup-meta` (audit R2), so a
      `.meta` and its `.sig`, renamed, can never pass for a backup and its `.sig`. Each `.meta`
      vouches for exactly one dump.

    Then, **outside the backup folder**, `deploy/status/last-backup` (mode `0644`): the finish
    time, size, encrypted or not, label, and both disks' free and total bytes, for Admin → System
    health. It holds no path, host or key, is mounted into the api read-only, and failing to write
    it never fails the backup ([system-health.md](system-health.md), ADR-0070). A backup that does
    not finish writes `deploy/status/last-backup-failure` instead — the time and the stage it
    reached, one fixed word — and a good one removes it. `--label` is at most 64 characters.

    The backup and the files beside it are `0600`, written as `.partial` and renamed only once the dump succeeded and
    `pg_restore --list` read it back from the same stream. **An existing backup is never
    overwritten**: two backups in the same second would share a name, so the second waits for
    the next second, and gives up rather than replacing the first.
11. **Optional encryption**: `--age-recipient` / `--age-recipients-file` (public keys) or
    `--gpg-recipient`. The plain dump never touches the disk. A **plaintext backup into a folder
    that already holds `.age` or `.gpg` backups is refused** (usually a forgotten setting), unless
    `--allow-plaintext`.
12. **Every backup is signed**: `ssh-keygen -Y sign -n budgetowl-backup` over the exact bytes on
    disk (after encryption), with the server's signing key.
    - **Where the key is:** `BACKUP_SIGNING_KEY`, else `/etc/budgetowl/backup-signing-key` (made by
      the VM bootstrap), else `~/.config/budgetowl/backup-signing-key`, made on first use.
    - **What it is:** ed25519 with no passphrase, so the timer runs unattended. It is mode
      `0600`, owned by the operator account, and refused if it is any looser or is someone else's.
    - **Its public half:** made beside it as `<key>.allowed_signers`, one line:
      `budgetowl-backup namespaces="budgetowl-backup,budgetowl-backup-meta" ssh-ed25519 …`.
      A round-3 line lists only `budgetowl-backup`. It still verifies backups for a restore, and
      rotation makes its own line fresh from the public key.
    - `--print-signing-key` prints that line.
13. **Rotation.** `--keep N`, `--keep-weekly N` and `--keep-monthly N` are tiers. Leaving
    `--keep` out means no rotation. **`--keep 0` is refused** (it would delete every nightly
    backup but tonight's), and the weekly and monthly tiers need `--keep`. 0 is allowed for a
    weekly or monthly tier, meaning none.
    - **What is kept:** the newest N nightly backups, plus the newest of each of the last N ISO
      weeks, plus the newest of each of the last N months.
    - **What is pruned:** only unlabelled backups that are provably this server's and this
      install's:
      - a real date in the name, not in the future;
      - a `.sig` (backup namespace) and a `.meta.sig` (`.meta` namespace) that verify against
        this server's key;
      - a `.meta` naming that file, carrying that file's exact SHA-256, and naming this install.

      Anything else in the folder is never counted and never deleted: labelled backups, other
      installs', unsigned ones, ones signed by another key, names with impossible dates
      (`20261399`) and names in the future. A name `date -d` cannot read no longer stops the
      nightly job. A pruned backup goes with its `.sha256`, `.sig`, `.meta` and `.meta.sig`.
    - **Backups from before round 4 are never pruned.** Round-2 backups have no `.meta.sig`, and
      round-3 ones have a `.meta` signed in the backup namespace with no SHA-256. While one of them
      is the newest earlier backup, rotation does not run, so **the first nightly run after the
      upgrade skips rotation**; from the second night it runs normally, and the old ones stay until
      the operator moves or deletes them.
14. **Rotation never loses the real history.** Nothing is pruned:
    - when the new backup has nobody in it (a new, unset-up install);
    - or when the newest earlier backup (with a real, past date) is not one rotation could
      prune: another install's, another server's, or unsigned.
      The install is `left(md5('budgetowl:' || instance_settings.created_at), 16)`, which a new
      install never shares with an old one.

    This is the scenario the audit raised: the VM is rebuilt, the old share is mounted at the
    timer's path, and 14 nights later no real backup is left.

### `deploy/restore.sh`

15. **One read of the share, then signature first.** Before anything else, the backup and its
    `.sig` and `.sha256` are copied **once** into a private `mktemp -d` folder (0700, removed on
    exit). From then on only the copy is read: the signature check, the checksum, `pg_restore
    --list` and the restore itself (audit N1). A NAS that showed the real file to the check could
    otherwise show a forgery to the restore, which comes later: after the database is started,
    the app stopped and the scratch database made, up to minutes. **The copy of a plaintext backup
    is plaintext**, on the server's own disk, which already holds the database it is about to
    become; an `.age` copy stays encrypted. `TMPDIR` chooses where it goes. It is refused if any
    of these holds:
    - it is on a network filesystem (audit I1);
    - it is inside the backup's folder (audit I1);
    - it is not owned by root or the operator (round 5);
    - others can write to it and it is not root's and sticky (round 5);
    - any folder above it fails the same checks (round 5).

    Anyone able to rename entries in TMPDIR could otherwise move the private copy's folder aside
    right after "Signature good" and put a forgery in its place, which is N1 again, or read a
    plaintext copy.

    **Stale copies.** At the start, private copies left by restores that were killed are removed:
    the operator's own `budgetowl-restore.*` folders whose recorded process is no longer running.
    "Running" means the pid **and its start time** (field 22 of `/proc/<pid>/stat`) still match,
    so a reused pid does not keep a stale copy alive. The pid file is the first thing in a new
    copy's folder: it is written beside the folder and renamed in whole.

    The signature is checked on the copy, before anything else reads it, including before
    decryption.
    - **How:** `ssh-keygen -Y verify -I budgetowl-backup -n budgetowl-backup` against an
      allowed-signers file. `--signers FILE` names the trusted servers; the default is this
      server's own `<key>.allowed_signers`.
    - **The signers file is a trust anchor** (audit N3, R1). It is refused with exit 6 unless it
      is:
      - owned by root or the operator, and writable by nobody else;
      - in folders that are all root's or the operator's and that nobody else can write (or root's
        and sticky);
      - **on a local disk**. On NFS and the like, a file's owner is whatever the machine that wrote
        it claimed, so an owner check there proves nothing;
      - not inside the backup's folder.

      `backup.env` is checked the same way.
      - **Symlinks:** the path is resolved whole with `readlink -f`, so a symlinked file is judged,
        parents and all, by where it really is.
      - **Network filesystems:** the list is `nfs*`, `cifs`, `smb*`, `fuse*`, `9p`, `ceph`,
        `glusterfs`, `afs`, `lustre`, `ocfs2`, `gfs2` and `gfs2meta`. For trust files, a type
        `stat` cannot name (`UNKNOWN (0x…)`) counts as network too.
      `BUDGETOWL_EXTRA_NETWORK_FS` can **add** types, never remove one; the deploy check uses it to
      make `/dev/shm` stand in for a network filesystem.
    - **Run as root by mistake** (audit I2): every "not yours" refusal names the owner. When it
      is run as root or under `sudo`, it advises `sudo -u <owner>` **only when the owner is the
      configured operator**. The operator is `BUDGETOWL_OPERATOR`, else the VM's `BUDGETOWL_USER`,
      else the signing key's owner. Otherwise it says the owner is neither root nor the operator.
    - **Refused, exit 6:** no `.sig`, or a signature by a key not listed. The same goes for a
      changed file.
    - **A new server after a disaster** has a new key, so the operator gives the old server's line
      with `--signers`. A file may hold several lines, old and new.
    - **`--allow-unsigned`** is the explicit override, for a backup the operator made themselves.
      That includes one from before backups were signed. It prints a warning that the contents
      run as the database **superuser**.
16. **Checksum second**, mandatory, compared by value (exit 3). It catches damage; the signature
    catches everything else.
17. The age identity is read **once, into memory**, so `--age-identity <(cat /media/usb/key.txt)`
    works and the key file can be put away as soon as the restore starts.
18. **Leftovers** from an interrupted restore are found before anything happens (exit 7):
    - the live database is missing but `budgetowl_restore_previous` or `…_scratch` exists;
    - or `…_previous` still exists beside the live one;
    - or `budgetowl_restore_failed` exists: the restored database an operator set aside when
      going back (`go_back`'s own instructions create it).

    The message gives the exact SQL to put things back or to drop it.
19. `pg_restore --list` must read it. **The date it was really made** (the archive's own
    "Archive created at", inside the signed bytes) is printed. It is compared with the date in the
    file's name, which is not signed (audit N2). More than a day apart, or either unreadable, is
    refused with exit 8, unless `--accept-date-mismatch`. That stops an old signed backup renamed
    to tonight's name from rolling the data back unnoticed. **A database with any table in
    `public` is refused** without `--replace` (exit 4), before anything is stopped.
20. It restores into `budgetowl_restore_scratch` (a fixed name) with `--single-transaction
    --exit-on-error --no-owner --no-privileges`, while the api and web are stopped. A failure drops
    the scratch database and starts what was running. If that start fails, it says Nightjar Budget is
    **STOPPED**.
21. **What came back is checked before it is used**:
    - a Flyway history must exist, with no failed migration;
    - the schema must not be newer than the highest migration in this version's api image (exit 5).

    If the image cannot be read, that is also exit 5 (fail closed). `--skip-version-check` is the
    override.
22. With data present (`--replace`), a **safety backup** is taken first, signed by this server, and
    encrypted:
    - an `.age` restore encrypts it to `age-keygen -y` of the identity being used;
    - otherwise it follows `backup.env`, or `--safety-age-recipient` / `--safety-gpg-recipient`.

    It is therefore never plaintext when the operator encrypts. Rule 11 makes a plaintext safety
    backup into a folder of encrypted ones fail, and then nothing is replaced.
23. **The swap is one transaction**: `ALTER DATABASE <live> RENAME TO budgetowl_restore_previous;
    ALTER DATABASE budgetowl_restore_scratch RENAME TO <live>`.
    - **Why it is safe:** PostgreSQL runs both renames in one `BEGIN … COMMIT` (checked), so there
      is never a moment with no database under Nightjar's name.
    - **Dropping the old one:** `…_previous` is dropped **only once the api is healthy** on the
      restored data. Until then it is kept, and the exact commands to go back to it are printed.
24. Grants are re-applied by `deploy/db-init/10-create-app-role.sh` (ADR-0030). The counts of
    people, households, accounts and transactions are printed before and after.

**Test restore (`deploy/test-restore.sh BACKUP`)** restores into a second Compose project,
`budgetowl-restore-test`, on `127.0.0.1:8481`, with **its own throwaway passwords**. They live in
`~/.local/state/budgetowl/restore-test.env`, 0600; only the image tag is read from `.env`. The
backup is checked exactly like a real restore (one read into a private copy, signature first;
`--signers`, `--allow-unsigned`, `--accept-date-mismatch` are restore.sh's). `--clean` removes the
copy and its env file. If that file has gone, it makes a throwaway one so `down -v` can still
run. It then **checks** that no container or volume of the project is left, and says so only if
that is true; otherwise it lists what is left and exits 1 (audit N5). The project name is fixed in
the script, so neither command can reach the real instance.

### Upgrades: `deploy/upgrade.sh`

25. **There is no upgrade without a backup.** `--backup-dir` (or `BACKUP_DIR` in `backup.env`) is
    required. The pre-upgrade backup is encrypted and signed like the nightly one (rule 5), and a
    failed backup stops the upgrade.
26. Stops before the backup, changing nothing, when the api would be given `BCRYPT_STRENGTH`
    below 12, empty, or not a number (`check_bcrypt_strength`, lib.sh): the api refuses to start
    with one ([security-model.md](../architecture/security-model.md)), so going on would leave a
    stack that never becomes healthy. It reads `docker compose config`, so an override file
    counts; the shipped `docker-compose.yml` does not pass `BCRYPT_STRENGTH` at all, so a line in
    `.env` alone changes nothing. It checks again after fetching the new code, while the old
    version is still the one running. Refuses a checkout with local changes to tracked files. `--ref` must look like a branch, tag
    or commit name: `^[A-Za-z0-9][A-Za-z0-9._/-]*$`, with no `..`. It reaches git only after
    `--end-of-options`, and is resolved to a commit before checkout.
26a. **Room to work, before the backup.** On a real install the build cache reached 21.6 GB,
    the disk filled, Postgres stopped, and an upgrade left the app down. So after the refusals in
    rule 26, and before the backup, `check_disk_space` (lib.sh) measures the free space on the
    filesystem holding Docker's data root (`docker info --format '{{.DockerRootDir}}'`), and on
    the backup folder's (its nearest existing parent, if `backup.sh` has not made
    it yet). It measures once when they are the same filesystem. Each needs `--min-free-gb`, which
    defaults to 5; `0` skips the check. A bad `--ref` or `--min-free-gb` is refused (exit 2)
    before anything is measured or cleared.
    - **How it measures:** `df -k --output=avail` (and `source`, `target` for the message), one
      field per line, so a device or mount point with spaces in its name cannot shift a column.
      Without GNU df's `--output`, it uses `stat -f -c '%a %S'`. A negative "avail" counts as 0.
    - **Docker's disk is short:** it clears the build cache (`docker builder prune --force`, never
      `--all`) and measures again. **If either disk cannot be measured again, it stops:** it was
      short a moment ago, and an empty answer is no proof of room.
    - **Still short:** it stops (exit 1) before the backup. It says which disk, how much is free
      and how much is needed, and that nothing else was changed. It also says what to free: the
      project-scoped image prune, old backups and other files, and never a volume.
    - **The backup folder is short on a disk of its own:** clearing the cache cannot help, so it
      stops without clearing.
    - **A disk it cannot measure is a warning, never a stop.** That covers a daemon on another
      machine (`DOCKER_HOST` or a context that is not `unix://`), and a data root that this
      machine cannot see or that Docker will not report.
27. `git pull --ff-only` (or `--ref`, or `--no-pull`), then `docker compose build --pull` with
    `BUDGET_OWL_BUILD_VERSION` set by `build_version` (lib.sh): `VERSION` exactly at the tag
    `v<VERSION>`, else `VERSION+<short commit>`, and `VERSION` alone with no git. Compose passes it
    to the api image as the `BUILD_VERSION` build argument; without it the image reports the
    release in `pom.xml`, which must equal `VERSION`. Then
    `docker compose pull db`. **Images are built locally today**; none are published, so
    `docker compose pull` fails for api and web. `--no-build` uses images already present.
    It adds nothing to `.env` (0.8.0, ADR-0077): the server makes and keeps its own connections
    key, and a `BUDGETOWL_CONNECTIONS_KEY` already there is left as it is and still wins
    ([bank-connections.md](bank-connections.md) rule 3a). A key added there after the server made
    its own would replace it, which is why the 0.7.0 step that added one is gone.
28. `docker compose up -d`, then wait up to 300 s for the api to be healthy. Flyway runs every new
    migration as the api starts, and the api is healthy only after all of them succeed.
    Once healthy it prints the sections of `CHANGELOG.md` above the one for the version it
    upgraded from (all of them when that checkout had no `VERSION`), leaving out empty ones;
    nothing when the commit, or `CHANGELOG.md`, did not change.
28a. **Clean-up, after a healthy upgrade and only then.** It never runs after a failed build or a
    failed health check, and it runs only after "Pre-upgrade backup: …" and the rollback commands
    (rule 29) are on screen, so nothing it does can hide them. From there `upgrade.sh` ignores
    Ctrl-C. `clean_up_in_child` runs the clean-up in a child bash under `timeout`
    (`CLEANUP_TIMEOUT`, 900 s), which puts it in a process group of its own, out of the terminal's
    reach. The script then exits 0 explicitly, so a hang or an interrupt cannot turn a finished
    upgrade into a failed one. `clean_up_after_upgrade` (lib.sh) removes two things, in this order:
    1. **Dangling images labelled with this project**:
       `docker image prune --force --filter label=com.docker.compose.project=<project>`, with the
       name taken from `docker compose config`. A missing name, or one Compose would not accept,
       means no image is pruned, with a warning. Compose labels every image it builds. Without
       `-a`, only dangling images go, and Docker never removes an image that a container uses.
       Docker 29's containerd image store keeps no dangling image when a tag moves, so there is
       often nothing to remove.
    2. **The build cache, beyond the 2 GB most recently used** (`BUILD_CACHE_KEEP`). It tries
       `--max-used-space` (Docker 28 and later), then `--keep-storage` (24 to 27), then a plain
       prune. Each Docker refuses a flag it does not know before pruning anything, so it moves to
       the next form **only when Docker says the flag is unknown**. Any other failure is a
       warning, and nothing more is tried. `--reserved-space` is not used: on its own it keeps
       nothing, and from Docker 28 `--keep-storage` is an alias of it.

    Images come first, because cache that an old image still holds cannot be freed until the
    image is gone. It logs what Docker says each prune reclaimed, and the disk's free space after.
    **It never fails the upgrade:** a failed prune is a warning, and the exit is 0. `--no-prune`
    skips it. It **never** runs `docker system prune`, anything with `--volumes`, `docker volume`,
    `image prune -a` or `--all`, and never removes a container. The deploy check asserts this
    twice. Across every stand-in run, no command names any of them, and every build-cache prune
    is one of the three forms above. A static rule over every script in `deploy/` finds
    `system prune`, `volume rm|prune`, `--volumes`, and `-a` or `--all` on an image or builder
    prune (`-af` included), outside comments. The rule has one reviewed exception: test-restore.sh
    tells the operator how to remove its own throwaway copy. A rollback (rule 29) rebuilds the old commit, so it needs no old
    image. With the cache cleared, that build downloads its dependencies again.
29. **It never rolls back by itself.** It prints the exact commands: previous commit, build, and
    `restore.sh --replace <pre-upgrade backup>`, with `--age-identity` when that backup is `.age`.

### Rollback

30. **Rolling back means the previous version AND the pre-upgrade backup, together.** Flyway's
    default `ignoreMigrationPatterns` is `*:future`, so the old version may start against a newer
    schema without complaint. `restore.sh` enforces the other half (rule 21).

### The repeatable check: `tools/deploy-check.sh`

31. The real stack from nothing, as its own Compose project (`budgetowl-deploycheck`; any name
    without `check` in it is refused). It has its own env file of random passwords, its own
    signing keys (a "server 1" and, after the disaster, a "server 2"), and a `BACKUP_ENV_FILE` that does not exist.
    It never reads `.env` or `/etc/budgetowl`. 102 checks, in these steps (the output names each
    check):
    - **Empty install**: rotation does not run; the signing key is made on first use.
    - **Household**: set up through the API; the pool connects as `budgetowl_app`.
    - **Back up**:
      - file modes, the name, and the signature;
      - no session or token rows;
      - an age backup;
      - plaintext refused among encrypted backups;
      - key files refused, whatever they are called;
      - a second backup with the same name refused, the first intact (a fake `date`);
      - a writable parent folder refused; a symlinked `--out` accepted.
    - **Refusals**:
      - data present without `--replace` (exit 4);
      - a damaged checksum (exit 3);
      - a changed file with a recomputed checksum (exit 6);
      - a forged `.age` with no signature, and with a real backup's `.sig` beside it (exit 6);
      - a backup signed by another key (exit 6);
      - in every case, no safety backup and unchanged data;
      - a plaintext safety backup among encrypted ones, which replaces nothing;
      - `--allow-unsigned` works and warns, and the previous database is dropped once the app is
        healthy.
    - **Leftovers**: a missing live database with `…_previous` present is refused (exit 7).
    - **Disaster**:
      - `down -v`; then a new signing key refuses the old backup (exit 6);
      - `--signers <old line>` restores it to the fourth decimal;
      - an old phone token gets 401, and the pool is still `budgetowl_app`.
    - **Encrypted `--replace`** with `--age-identity <(cat …)`: the safety backup is `.age`,
      `0600`, signed by server 2, and holds the newer row.
    - **Rollback guard**: a schema-9999 backup is refused (exit 5) and nothing changes.
    - **test-restore.sh**:
      - the copy runs with the backup's data and a database password that is not the real one;
      - `--clean` removes it;
      - a forged backup is refused (exit 6).
    - **Rotation**:
      - exactly the survivors an independent statement of the policy predicts. The fakes carry
        real signatures: by this server, or, for the ones rotation must leave alone, by another
        key. There is also an impossible date and a future date;
      - companions removed with each pruned backup;
      - nothing pruned after another install's backup, or one another key signed.
    - **Round 3 additions**:
      - **N1:** the file on the share is swapped for a validly made forgery as soon as "Signature
        good" is logged, while the restore is still running. The real data must come back, and
        the private copy must be gone afterwards;
      - **N2:** a renamed backup is refused (exit 8), and restores with `--accept-date-mismatch`;
      - **N3:** a signers file writable by others, or in the backup folder, is refused (exit 6),
        and so is a writable `backup.env`; an empty variable overrides `backup.env`;
      - **N6:** a folder whose parent another user owns is refused (only when run as root);
      - **N7:** `--keep 0` is refused;
      - **N5:** `--clean` with its settings file deleted still removes the copy, and checks;
      - **info items:** invitation rows are absent; the `.meta` is signed and names its backup;
        a leftover `budgetowl_restore_failed` gets exit 7.
    - **Round 4 additions**:
      - **R1:** a signers file in a folder others can write is refused, and so is one on a "network
        filesystem" (`/dev/shm` with `BUDGETOWL_EXTRA_NETWORK_FS=tmpfs`). The same file is accepted
        once the stand-in is removed;
      - **R2:**
        - a `.meta` and its `.sig`, renamed to a backup's name with a fresh checksum, are
          refused (exit 6);
        - the `.meta` is signed in its own namespace and carries the dump's SHA-256;
        - in rotation, a fake whose signed `.meta` vouches for different bytes, and one in round 3's
          format, are both left alone;
      - **I1:** a TMPDIR on a "network filesystem" or inside the backup folder is refused. A stale
        private copy (dead pid, a plaintext dump inside) is removed at the start of the next
        restore;
      - **I2:** run as root, the refusal says to run it as the folder's owner;
      - **I4:** test-restore.sh restores the *renamed* backup with `--accept-date-mismatch
        --skip-version-check`, so both have to reach restore.sh.
    - **Round 5 additions**:
      - a TMPDIR others can write to (not sticky) is refused;
      - a signers file reached through a symlink is judged by its target's folders;
      - a stale copy whose pid is alive but whose start time differs is removed, and one
        belonging to a running process is left alone;
      - root's advice names `sudo -u` only for the operator;
      - a `.pub` swapped beside the signing key stops the backup and rotates nothing.
    - **Upgrade disk guard and clean-up** (a stand-in `docker`, `df` and `sleep`, and a stand-in
      `backup.sh` in a copy of `deploy/`, each logging to one ordered events file; no Docker is
      reached). It checks:
      - 2 GB free of 5: the cache is cleared, then it stops before the backup (exit 1), and
        nothing else ran. The message gives free, needed, "Nothing else was changed", the scoped
        image prune, and "Never remove a Docker volume";
      - 2 GB, then 40 GB once the cache is cleared: the clearing comes before the backup, and it
        goes on;
      - a healthy upgrade: nothing is pruned before `up -d`, then the project's dangling images,
        then the cache with `--max-used-space 2gb`, and how much each reclaimed;
      - a Docker without `--max-used-space` gets `--keep-storage 2gb`;
      - a failed build, or an api that never becomes healthy: exit 1, and nothing pruned;
      - `--no-prune` prunes nothing; every prune failing still exits 0, with warnings;
      - an unreadable data root warns and goes on; a short backup disk of its own stops without
        clearing; `--min-free-gb 1` goes on; `--min-free-gb lots` is exit 2;
      - on a short disk, a bad `--ref` and `--min-free-gb -1` are exit 2, pruning nothing;
      - a device and mount point with spaces in their names, a negative "avail", and a df with no
        `--output` (so `stat -f` answers) are all measured right, and the shortage found;
      - short, then unmeasurable after clearing: it stops;
      - no project name, or `name: "x y"`: no image prune, and a warning;
      - a failure that is not an unknown flag is not retried in another form;
      - the clean-up comes after the backup's path and the rollback lines. A hung clean-up is
        stopped by the time limit, and the upgrade exits 0. SIGINT to the whole process group
        during the clean-up still gives exit 0, with the clean-up finished. (Removing only the
        `trap '' INT` does not fail this check: `timeout`'s own process group already keeps the
        signal away. The trap is a second guard.);
      - the static rule catches each of nine forbidden forms and passes the real lines;
      - across every run, no command names a volume, `system prune`, a container, `rmi`, `-a` or
        `--all`, and every image prune carries the project's label.

      `tools/deploy-check.sh --upgrade-only` runs only these. It needs no Docker daemon, and
      `tools/verify.sh packaging` runs it when Docker is not running.
32. `tools/verify.sh packaging` runs it, and so does CI's Packaging job (with `age`; GitHub's runner
    has `ssh-keygen`).

### Proxmox: `deploy/proxmox/create-vm.sh`

33. Runs as root on the Proxmox host. Creates a **VM, not an LXC**: Docker in an unprivileged LXC
    needs `nesting=1` (and often `keyctl=1`), shares the host kernel, and is not something Proxmox
    recommends for Docker.
34. Downloads Debian 13 `genericcloud-amd64` over HTTPS from `cloud.debian.org`, verified against
    `SHA512SUMS` from the same folder.
    - **No signature exists:** Debian publishes none for cloud-image checksums. `SHA512SUMS.sign`
      is a 404 for trixie (checked 2026-11-27), and Debian's guidance is TLS. A `.sign`, if one
      appears, is checked with `gpgv`.
    - **Pinning:** `--image-sha512` pins a hash the operator checked. `--image-base` takes a
      **dated build folder** (e.g. `…/trixie/20261123-2671`), whose file name carries the build,
      so a pin does not break at Debian's next build. It must be on `cloud.debian.org` or
      `cdimage.debian.org`.
    - **Paths:** `--image-dir` must be an absolute path of `[A-Za-z0-9._/-]` with no `..`.
35. **The VM runs the commit the operator reviewed.** The default `--ref` is the branch the host's
    checkout is on, and `BUDGETOWL_COMMIT` is that checkout's `HEAD`. The bootstrap embedded in the
    snippet is taken from that commit (`git show <commit>:deploy/proxmox/bootstrap-vm.sh`), not
    from the working tree, and a `deploy/` folder with uncommitted changes is refused. The bootstrap refuses to
    build if `git rev-parse HEAD` differs after cloning. `--commit SHA` pins another commit;
    `--no-commit-check` skips the check, for a ref chosen deliberately.
36. Refuses an existing VMID (a VM or a container) **before** anything is downloaded or written,
    the snippet included. Every argument is validated against a strict pattern. `--dry-run`
    prints every command; `--print-user-data` prints the snippet.
37. The VM has virtio-scsi-single, the guest agent, `onboot=1`, a serial console, and defaults of
    2 cores, 4096 MiB and 32 GiB.
38. The cloud-init **user-data snippet holds no secrets**: an SSH **public** key, a user name, a
    git URL, a ref and a commit id. No password is set, and a file containing `PRIVATE KEY` is
    refused.
39. First boot runs `deploy/proxmox/bootstrap-vm.sh`, which:
    - installs Docker Engine and Compose from Debian's own archive (`docker.io`, `docker-cli`,
      `docker-compose` 2.26.1 as a CLI plugin) and `openssh-client`;
    - sets the firewall:
      - its own nftables table, never `flush ruleset`;
      - an **input** chain with policy drop, SSH only;
      - a **raw-priority prerouting** chain that drops anything not from `lo` addressed to
        `127.0.0.0/8` or `::1`. Docker before 28 DNATs a port published on `127.0.0.1` for
        packets from **any** interface, and those packets are forwarded, never input.

      It is loaded with `systemctl reload` or `start`, **never `restart`**: Debian's
      `nftables.service` has `ExecStop=nft flush ruleset`, which wipes Docker's rules. Recovery
      if they are wiped: `systemctl restart docker`;
    - turns on unattended security upgrades;
    - clones the repository and checks the commit (rule 35);
    - generates `.env` on the VM (0600, never replacing one), with no connections key: the server
      makes its own (ADR-0077);
    - builds and starts the stack;
    - **makes the signing key** (`/etc/budgetowl/backup-signing-key`, owned by the operator,
      0600), and writes `backup.env` with keep 14/8/12;
    - installs the nightly timer;
    - prints the allowed_signers line for the operator's password manager, and the warning to
      restore before mounting an old share at the timer's path.

## Data model

None. No migration. The scripts read `flyway_schema_history`, `instance_settings.created_at`,
`users`, `households`, `accounts`, `transactions`, `spring_session*` and `auth_tokens`. They write
nothing to the schema except what `pg_restore` and `10-create-app-role.sh` do.

## API

None. `tools/deploy-check.sh` uses `POST /api/setup/first-user`, `POST /api/auth/login`,
`POST /api/auth/token`, `GET`/`POST /api/accounts`, as a client.

## UI

None. Documented for the operator in `userguide/installing.md` (sections 1, 2, 5, 6) and
`userguide/run-it-on-proxmox.md`.

## Security considerations

### Threat model

**Assets.**

- The backup files, which hold the household's entire financial history.
- **The restore path itself**: a restore runs the backup's SQL as the PostgreSQL superuser. A
  forged dump can carry `COPY … TO PROGRAM`, `CREATE ROLE`, or an admin user with the attacker's
  own password hash.
- The signing key.
- The database passwords in `.env`.
- The connections key, in the `budgetowl-keys` volume (or `.env`), which opens every bank
  credential and notification address in the database. Never in a backup.
- The live database.
- On Proxmox, the hypervisor.

**Actors.**

- Someone who can **read or write the backup share**: a NAS on the LAN, as the guide suggests.
- Someone who gets a backup disk.
- Another local user on the server.
- A machine on the VM's network segment.
- The operator on a bad day.
- Whoever can tamper with a download or a git branch.

| # | Threat | Control | Where |
| - | ------ | ------- | ----- |
| T1 | **A backup is read by someone it was not meant for** | `0600` files; a `0700` folder whose parents others cannot write; `umask 077`; optional age/gpg encryption to a public key, with the plain dump never on disk; no private key allowed in the folder; a warning on network filesystems | rules 8, 9, 11 |
| T1b | **Safety and pre-upgrade backups written as plaintext** when everything else is encrypted (audit M1) | Every script reads `backup.env`. An `.age` restore encrypts its safety backup to the identity's own key. A plaintext backup into a folder of encrypted ones is refused, and then nothing is replaced | rules 5, 11, 22; deploy-check |
| T2 | **Backups written somewhere nobody thought about** | `--out` is required, with no default; the guide and the bootstrap say `/srv/budgetowl-backups` is on the VM's own disk until real storage is mounted | rule 7 |
| T3 | **A DB password on a command line or in a dump** | Every database command runs inside the container over its socket, with `psql -w`. `pg_dump` has no role passwords. The VM generates `.env`, and test-restore generates its own | rules 2, 6, 39 |
| T4 | **A live credential in a months-old backup**, or a signed-out phone coming back (audit L2) | Session **and** token rows are excluded; everyone signs in again; the guide says to review Devices | rule 3; deploy-check (401 for an old token) |
| T5 | **A restore silently overwrites a live database** | Refuses one with data without `--replace` (exit 4); a safety backup before the swap; the old database is kept as `…_previous` until the app is healthy | rules 19, 22, 23 |
| T6 | **A damaged backup is restored** | Mandatory checksum (exit 3); `pg_restore --list`; one transaction into a scratch database | rules 16, 19, 20 |
| T7 | **A forged backup is restored** (audit H1). Someone who can write to the share writes a dump and its checksum. age does **not** help: anyone can encrypt to the operator's public key, and age does not authenticate the sender. Round 1 claimed it did, and that was wrong | Every backup is signed by a key only the server holds (`ssh-keygen -Y`, namespace `budgetowl-backup`). Restore and test-restore copy the file **once** into a private folder (T7d), and check the signature **over that exact copy, before anything reads it, decryption included**, against the operator's allowed signers. Unsigned or badly signed is exit 6; `--allow-unsigned` warns about superuser | rules 12, 15; deploy-check (forged checksum, forged `.age`, borrowed `.sig`, other key) |
| T7d | **The share shows one file to the check and another to the restore** (re-audit N1, HIGH). A compromised NAS, or a co-tenant during the long gap before the restore reads the file | The share is read once, into a private 0700 copy; the signature, checksum, `--list` and restore read only the copy. **Cost:** a plaintext backup's copy is plaintext on the server's own disk, beside the database; it is deleted on exit | rule 15; deploy-check swaps the file on the share once "Signature good" is logged, while the restore runs, and requires the real data back |
| T7e | **An old signed backup renamed to tonight's name** (N2): a silent rollback | The archive's own creation time, inside the signed bytes, is printed and must be within a day of the name's date (exit 8, `--accept-date-mismatch`) | rule 19; deploy-check |
| T7f | **The trust anchors themselves are writable** (N3, R1): whoever can edit the signers file or `backup.env` chooses what is trusted | Both must be owned by root or the operator and writable by nobody else, in folders nobody else can rearrange, and **on a local disk**, where an owner means something. The signers file must not be in the backup folder | rules 5, 15; deploy-check |
| T7g | **A `.meta` passes for a dump** (R2): a renamed `.meta` + `.meta.sig` verified as a backup in round 3, because both were signed in one namespace | `.meta` is signed in `budgetowl-backup-meta`, and carries the dump's SHA-256, so it vouches for exactly one dump and can never verify as one | rules 10, 13; deploy-check |
| T7h | **The private copy leaks or is reachable** (I1, round 5): a killed restore leaves a plaintext copy; a TMPDIR on the share, or one other local users can rearrange, defeats the point of copying | Stale copies the operator owns are removed at the next restore unless their pid and start time match a running process. A TMPDIR is refused if it is on a network filesystem, in the backup folder, or not owned by root or the operator. It is also refused if others can write to it and it is not root's and sticky, or if a folder above it fails the same checks | rule 15; deploy-check |
| T7i | **The public key beside the signing key is swapped** | Rotation derives the public half from the private key (`ssh-keygen -y`). `ssh-keygen -Y sign` itself already refuses a `.pub` that does not match, so the backup stops first | rule 13; deploy-check |
| T7b | **The signing key leaks** | It is ed25519, 0600, owned by the operator account, and refused if looser. It is outside the backup folder, and the key scan refuses it if it ever lands there. Only the public line leaves the server. Whoever holds the operator account or root holds the key: ADR-0026 territory | rules 9, 12 |
| T7c | **A rebuilt server cannot vouch for old backups** | The operator keeps each server's allowed_signers line in the password manager and passes it with `--signers`; a file can hold several | rule 15; deploy-check (new key refuses old backup; `--signers` accepts it) |
| T8 | **An upgrade migration fails halfway** | Each Flyway migration is one transaction; earlier ones stay applied; the api stays unhealthy; `upgrade.sh` backed up first and prints the rollback | rules 25–29 |
| T9 | **A downgrade after migrations** | Rollback is code AND backup; a backup newer than the image is refused (exit 5); fail closed if the image cannot be read | rules 21, 30 |
| T10 | **The restored database grants the wrong role** | `--no-privileges`, then the init script; deploy-check asserts `budgetowl_app` after a restore | rule 24 |
| T11 | **The stack is exposed to the network.** **Correction:** round 1 said publishing on `127.0.0.1` plus an input-chain firewall kept it local. On Docker before 28, which is what Debian 13 ships, a machine on the same segment can send packets addressed to `127.0.0.1` and Docker's prerouting DNAT forwards them to the container (audit M2) | Published on `${BIND_ADDRESS:-127.0.0.1}` (verify.sh asserts one port). On the VM, a raw-priority prerouting drop of non-`lo` traffic to `127.0.0.0/8` and `::1`. **A non-VM install with Docker before 28 is exposed the same way** unless its own firewall does this; the guide says so | rule 39; netns test (Testing notes) |
| T12 | **`create-vm.sh` runs as root on the hypervisor** | Every input validated (including `--image-dir` and `--image-base`); no `eval`, no `curl \| bash`; downloads go to `.partial` and are renamed only after the hash matches; `--dry-run`; the VMID is refused before anything is written; no storage or cluster configuration is changed | rules 34–36 |
| T13 | **A tampered cloud image** | HTTPS only; SHA-512 against `SHA512SUMS`; `--image-sha512` with a dated `--image-base`; `gpgv` if a signature ever appears. **Gap:** without a signature, trust rests on TLS to `cloud.debian.org` | rule 34 |
| T14 | **Secrets in the cloud-init snippet** (world-readable in snippets storage) | A public key, a user name, a URL, a ref and a commit id. Nothing else | rule 38 |
| T15 | **The VM reachable on more than SSH.** **Correction:** round 1 claimed "input policy drop, SSH only" covered it; published ports bypass the input chain (T11) | Input drop with SSH only, **plus** the prerouting drop; password SSH off; no root login; `reload`, never `restart`, so Docker's rules are not flushed (audit M3) | rule 39 |
| T16 | **The docker group is root** | Only the operator is in it, and the guide says what that means | rule 39 |
| T17 | **The VM builds code nobody reviewed**: the branch moved between review and first boot (audit L4) | The commit is pinned from the host's checkout and checked after cloning; `upgrade.sh --ref` is validated and passed after `--end-of-options` | rules 26, 35 |
| T18 | **Rotation deletes the real history** (audit M4; re-audit N4, N7) | No pruning after an empty install's backup, or when the newest earlier backup is not provably ours. Only backups whose `.sig` and signed `.meta` verify against this server's key are counted or pruned. Names with impossible or future dates are skipped, never fatal. `--keep 0` is refused. Weekly and monthly tiers. The guide says to restore before mounting an old share at the timer's path, or to stop the timer | rules 13, 14; deploy-check |
| T20 | **The backup folder's parents belong to someone else** (N6) | Every parent must be owned by root or the operator, as `StrictModes` requires. On NFS with `all_squash`, the guide says to map the anonymous user to the operator | rule 8; deploy-check (as root) |
| T21 | **`test-restore.sh --clean` says "gone" while the copy keeps running** (N5) | It takes the copy down even without its settings file, then checks that no container or volume is left before saying so | test-restore; deploy-check |
| T22 | **A revoked invitation comes back with a restore** | Invitation rows are not in the backup | rule 3; deploy-check |
| T23 | **The VM's snippet embeds a bootstrap nobody committed** | Embedded from the pinned commit; a dirty `deploy/` is refused | rule 35 |
| T24 | **A Proxmox vzdump of the VM** holds the signing key, `.env` and the database together, so it is worth more than any one backup | The guide says to keep vzdump archives away from the backup share and to encrypt them (Proxmox Backup Server client-side encryption) | run-it-on-proxmox.md |
| T25 | **The disk fills during an upgrade** and Postgres stops: every `build --pull` grows the build cache, and nothing removed it. Two real installs reached 16 GB and 21.6 GB, and the second was left down | Free space is measured before the backup, on Docker's disk and the backup folder's; the build cache is cleared first, and the upgrade stops if that is not enough. The project's dangling images and the cache over 2 GB are removed after every healthy upgrade | rules 26a, 28a; deploy-check |
| T26 | **A clean-up removes something the household needs** | Only the build cache and dangling images with this project's label, and only after a healthy upgrade. Never a volume, a container, `system prune`, `-a` or `--all`, which the check asserts across every run. A rollback rebuilds the old commit, so no old image is needed | rule 28a; deploy-check |
| T19 | **An interrupted restore leaves no live database** (audit L5) | Renames in one transaction; the old one kept until healthy; leftovers detected (exit 7) with the fix printed; "STOPPED" said plainly | rules 18, 23 |

### Audit round 2: what each finding became, and the sabotage that proves it

Each fix was broken on purpose, `tools/deploy-check.sh` (or the named test) was run, and the fix
was restored. "Caught by" is the check that went red.

| Finding | Sabotage | Caught by |
| ------- | -------- | --------- |
| H1 forged backup | restore skips `verify_signature` | "a changed backup with a recomputed checksum is refused on its signature", "... with a real backup's signature beside it", "a backup signed by another key is refused", "the old server's backup is refused by default on the new server", "test-restore.sh refuses a forged backup too" |
| H1 `--allow-unsigned` warning | warning removed | "... and says plainly that it runs as the database superuser" |
| M1 plaintext among encrypted | refusal removed | "a plaintext backup into a folder of encrypted ones is refused", "a restore whose safety backup would be plaintext among encrypted ones replaces nothing" |
| M1 safety backup of an `.age` restore | identity's key not used | "restore.sh --replace from the age backup", "the safety backup is encrypted, like the backup restored" |
| M2 loopback DNAT | prerouting chain removed (round 1's file) | netns test: attacker gets **200** with the input chain only, **000** with the fix; the VM itself still gets 200 |
| M3 flush on restart | not sabotaged | shown instead: Debian 13's `nftables.service` has `ExecStop=/usr/sbin/nft flush ruleset` and `ExecReload=/usr/sbin/nft -f /etc/nftables.conf` (read in the container) |
| M4 empty install prunes | people check removed | "... keeps the older real backup (--keep 1 did not remove it)" |
| M4 other install prunes | instance check removed | "nothing is rotated away when the newest earlier backup is from a different install" |
| M4 tiers | weekly tier keeps nothing | "keeps exactly the newest 2, one a week for 3 weeks, one a month for 4 months" |
| L1 key named `budgetowl-*` | the round-1 name filter put back | "backup refuses a folder holding an age key, even one named budgetowl-backup-key.txt" |
| L2 tokens restored | `auth_tokens` data kept | "... and no phone-token rows", "a phone token from before the backup no longer works" |
| L3 parent folders | parent walk skipped | "backup refuses a folder inside one that others can write to" |
| L3 `pwd -P` | logical `pwd` | "a symlinked --out works": `find -perm` sees the symlink's own 777 |
| L4 reviewed commit | not sabotaged in-tree | shown instead: bootstrap in Debian 13 with a wrong `BUDGETOWL_COMMIT` exits 1 and makes no `.env`; with the right one it proceeds |
| L5 leftovers | detection removed | "restore refuses when the live database is missing but the previous one is there" |
| L5 previous kept until healthy | never dropped | "... and the database from before was dropped once the app was healthy" |
| test-restore's own passwords | caller's env used (round 1's behaviour) | "... and with a database password of its own, not this install's" |
| Same-second backups (found in round 2) | overwrite guard removed | "a second backup with the same name is refused, and the first is not overwritten" |

**Round 3** (the re-audit of `ca9b758..6175fa6`):

| Finding | Sabotage | Caught by |
| ------- | -------- | --------- |
| N1 share read more than once | restore reads the share again instead of the private copy | "a restore whose file is swapped on the share after its signature was checked restores the real one". Sabotaged, it exited 0 **with the forged row restored** |
| N2 renamed old backup | date comparison skipped | "a signed backup renamed to a date three days later is refused (exit 8)" |
| N3 signers file trust | owner and mode not checked | "a signers file others can change is refused (exit 6)" |
| N3 signers in backup folder | location check made to miss | "a signers file in the backup's own folder is refused (exit 6)" |
| N3 backup.env trust | owner and mode not checked | "a backup.env that others can change is refused" |
| N4 rotation trusts files | signature checks removed | "... or when it is one this server did not sign", plus the exact-survivors check (the fakes carry real signatures by *another* key) |
| N4 impossible date | date guards removed | "a nightly run with an impossible date in the folder still succeeds, rotation included" (`date -d` killed it) |
| N4 future date | future-date skips removed | "... and a name dated in the future is neither counted nor removed" |
| N4 unsigned `.meta` | `.meta` left unsigned | "the .meta is signed too, and names its backup" (and rotation then keeps everything) |
| N5 `--clean` without its env | old behaviour put back | "test-restore.sh --clean takes the copy down even when its settings file has gone", "... and its volume, and only then says so" |
| N6 parent owners | owner check removed | "a backup folder inside one owned by another user is refused" (root only; skipped and said so otherwise) |
| N7 `--keep 0` | refusal removed | "--keep 0 is refused, not taken as 'delete them all'" |
| N7 empty override | `${!key:-}` put back | "... and an EMPTY BACKUP_AGE_RECIPIENT in the environment really does override it" |
| Info: leftover `_failed` | detection removed | "restore refuses while a set-aside budgetowl_restore_failed is still there (exit 7)" |
| Info: invitations | exclusion removed | "... and no invitation rows" |
| Info: dirty `deploy/` | refusal removed | by hand: with uncommitted changes in `deploy/`, `create-vm.sh --dry-run` exits 1 as written and runs once sabotaged |

**Round 4** (the audit's remaining hardening items):

| Finding | Sabotage | Caught by |
| ------- | -------- | --------- |
| R1 trust file on a network filesystem | the refusal removed | "a signers file on a network filesystem is refused (exit 6)" |
| R1 trust file's parent folders | the walk removed | "a signers file in a folder others can rearrange is refused (exit 6)" |
| R2 `.meta` namespace | `.meta` signed in the backup namespace again | "a .meta and its signature, renamed to look like a backup, are refused (exit 6)", "the .meta is signed in its own namespace, names its backup and carries its SHA-256" |
| R2 `.meta` vouches for one dump | the SHA-256 comparison removed from rotation | "keeps exactly the newest 2, one a week … and nothing it cannot vouch for" (the bad-SHA fake was pruned) |
| I1 stale copies | the removal loop pointed at nothing | "... and a stale private copy from a killed restore was removed at the start" |
| I1 TMPDIR on a network filesystem | refusal removed | "a TMPDIR on a network filesystem is refused" |
| I1 TMPDIR in the backup folder | refusal made to miss | "a TMPDIR inside the backup folder is refused" |
| I2 run as root | the root branch removed | "... and, run as root, says to run it as the folder's owner instead" |
| I4 flags through test-restore | the two flags dropped | "test-restore.sh brings the backup up on :8481" (the renamed backup is refused, exit 8) |

**Round 5** (the last small round):

| Finding | Sabotage | Caught by |
| ------- | -------- | --------- |
| TMPDIR others can write to | ownership and mode check removed | "a TMPDIR others can write to (and not sticky) is refused" (and the restore then went ahead: "... and the data is as it was" failed too) |
| Symlinked trust file | round 4's resolution put back | "a signers file reached through a symlink is judged by where it really is (exit 6)" |
| `sudo -u` advice | advice given whoever the owner is | "... and, as its owner is not this install's operator, does not tell root to become them" |
| Reused pid | start time ignored | "... and so was one whose pid now belongs to another process (a different start time)" |
| `.pub` swapped beside the key | **not catchable**: `ssh-keygen -Y sign` refuses a mismatched `.pub` before rotation is reached | "... and a .pub swapped beside the signing key stops the backup, and rotates nothing away" proves the outcome; the `ssh-keygen -y` derivation is a second line |
| `UNKNOWN*`, `ocfs2`, `gfs2` | not tested | no such filesystem in the sandbox; the list is code-reviewed only |

### Things this does not protect against

- **Anyone with root, the operator account, or the Proxmox host.** They can read the volume, the
  environment, unencrypted backups and the signing key, and so sign a backup of their own.
  ADR-0026 accepts this: the operator owns the box.
- **The restore still runs as the superuser.** Signing decides *whose* SQL runs; it does not
  reduce *what* that SQL can do. See open question 2.
- **The superuser password in the api container's environment** (ADR-0030 correction). Unchanged.

## Edge cases

- **A fresh install that started once** has 32 empty tables and is refused without `--replace`;
  the message says `--replace` is safe there.
- **`DB_APP_PASSWORD` set without `DB_APP_USER`** fails authentication on every start.
  `.env.example` must carry both; this agent cannot edit `.env*`, so it was reported.
- **Backups from before signing** have no `.sig`. They need `--allow-unsigned`, with its warning.
- **A backup with no Flyway history**, or one recording a failed migration, is refused.
- **Disk space**: a restore needs room for two copies of the database until the app is healthy.
  An upgrade needs `--min-free-gb` (5 GB by default) on Docker's disk and the backup folder's
  before it starts (rule 26a). Base images that `--pull` replaced are not removed, because they
  carry no project label. Neither are old `postgres` images. Each is a few hundred MB per update,
  not the build cache's tens of GB, and `docker system df` shows them.
- **gpg recipients** must be trusted in the keyring; the script does not override trust.
- **Two restores at once** are not locked against each other. A second one finds `…_scratch` or
  `…_previous` and either reuses the scratch name or stops at exit 7.

## Out of scope

- **Backups in the admin console** (admin-console.md).
- **Point-in-time recovery (WAL archiving).**
- **Automatic rollback** (rule 29).
- **Publishing images.**
- **An LXC recipe** (rule 33).
- **A non-superuser restore**: open question 2. Deliberately not this slice, by the owner's
  decision.

## Open questions

1. **Publishing images to ghcr.io** and signing them (cosign). Owner.
2. **Restore as a non-superuser owner (follow-up, recorded by owner decision).** ADR-0030's
   correction says the owner is a superuser, so a restore can run `COPY … TO PROGRAM`, create
   roles and so on. Signing (T7) limits that to backups this server made. Demoting the owner to a
   non-superuser role, created by the init script and owning the database, would close it
   outright. It would also take the superuser credentials out of the api container. It needs its
   own ADR, because it changes how Flyway connects and how existing installs are upgraded.
3. **A release branch or tags.** There are none. Until PR #7 merges, `main` does not contain
   these scripts: clone the working branch and use it as `--ref` (the guide shows how).
   `create-vm.sh` defaults to whatever branch the host's checkout is on.
4. **Signing key rotation.** There is no command for it; a new key means keeping both lines in
   the signers file. Cheap to add when someone needs it.
5. **Older backups and rotation (I5).** Round-2 backups (no `.meta.sig`) and round-3 backups
   (`.meta` signed as a backup, no SHA-256) are never pruned. While one is the newest earlier
   backup, rotation does not run, so the first nightly run after the upgrade skips rotation. No
   install exists from that window. If one does, move those backups aside once.
6. **Restoring large plaintext backups** needs room in `TMPDIR` for one copy (N1's cost). An
   `.age` backup's copy is still encrypted.

## Testing notes

**Proven in the dev container on 2026-11-28 (round 5)**: `tools/deploy-check.sh` passed 102 of 102,
against images built from the merged branch (68 in round 2, 88 in round 3, 96 in round 4). The sabotage tables
above list each check made to fail.

**A flaky test, found in round 4 and fixed.** The "damaged checksum" case replaced the
checksum's first hex digit with `0`. One time in sixteen it already was `0`, the checksum still
matched, and the restore succeeded. It now flips the digit to a value it is not. It may also
explain the single failure inside `verify.sh` in round 2, which was put down to same-second backups
(a real bug too, fixed then).

**Measured** (unchanged from round 1):
- **Memory at rest:** api about 490 MiB, db about 77 MiB, web about 5 MiB.
- **Disk:** 65 MB for a household with two accounts. A backup is 168 KB.
- **Time:** one run of the check takes about 2 min 10 s.

**The loopback-DNAT test (M2)** ran in a privileged `debian:trixie` container with three network
namespaces: an attacker, the VM and a container.
- **The setup:** a DNAT rule in the VM stands in for Docker's. Like Docker before 28, it takes
  `127.0.0.1:8080` from any interface. The attacker routes `127.0.0.1` to the VM's address on
  the shared segment.
- **No firewall:** HTTP 200.
- **Round 1's input-only firewall:** HTTP 200.
- **The firewall `bootstrap-vm.sh` writes now:** refused. The VM itself still got 200 through
  loopback.
- **Loading it twice** left one `budgetowl` table and the Docker-like table intact.
- **Not tested:** real Docker 26 on a real network segment. The DNAT rule is an nftables
  equivalent of Docker's iptables rule, not Docker's own.

**The bootstrap** ran in `debian:trixie`, with `NET_ADMIN`:
- **The commit check:** a wrong `BUDGETOWL_COMMIT` was refused (exit 1, no `.env`); the right one
  went ahead.
- **The signing key:** 0600, owned by `owl`, and passes `check_private_file` as `owl`.
  `backup.env` reads back through `load_backup_env`.
- **The rest:** the firewall loaded; `systemd-analyze verify` passed; a second run left the
  `.env`, the key and the single table unchanged.
- **The snippet:** passes `cloud-init schema`, embeds the bootstrap byte for byte, and holds no
  secrets.

**Still not tested:**
- `qm`, `pvesm`, `qm importdisk` and a real cloud-init first boot on Proxmox VE.
- The systemd timer firing on a real VM.
- The Proxmox flags were written from general knowledge; `pve.proxmox.com` was not reachable from
  the sandbox.

**Sandbox image builds** (as in round 1): built from the same Dockerfiles with the proxy's CA
mounted, the `apk upgrade` layer skipped, and the jar built on the host. CI builds the real
images and runs the same check.

**The upgrade disk guard, 2026-12-30.** The stand-in checks above all pass (`--upgrade-only`, in
about a second). Each was also made to fail by breaking the code:
- pruning before the health check;
- no disk check, or one after the backup;
- `image prune -a`, or a prune with no project label;
- a cleanup failure that reaches the exit code;
- `--no-prune` ignored.

Real Docker 29.9.3 in the dev container, on a throwaway daemon with the classic image store, showed:
- Compose labels each image it builds with `com.docker.compose.project`;
- the label filter removed only that project's dangling images;
- `--reserved-space` alone pruned everything reclaimable, while `--max-used-space` kept the cap;
- cache that a dangling image held became reclaimable only once the image was gone;
- `docker builder prune` prints `Total: …`, where Docker 24 to 27 print `Total reclaimed space: …`;
- dockerd mounts its data root onto itself, so the same disk has two mount points. Two disks
  are therefore told apart by device, not by mount point.

**Not tested:** Docker 24 to 27 themselves (the `--keep-storage` fallback ran only against the
stand-in), rootless Docker, and a real disk filling.

**Found by testing, and fixed**:
- **Round 1:** Debian's `docker.io` only *Recommends* `docker-cli`; Compose 2.26 rejects
  `run --pull never`; `DB_APP_PASSWORD` without `DB_APP_USER` fails every start.
- **Round 2:**
  - `test-restore.sh` exited silently with status 2 on a machine with no `.env` (`sed` under
    `pipefail`).
  - The deploy check's own `grep -q` on a listing failed its pipe under `pipefail`.
  - **Two backups in the same second shared a name, and the second silently replaced the
    first.** It surfaced as one intermittent failure inside `verify.sh`, in the rotation step,
    which takes two backups back to back. It is now refused (rule 10), and tested
    deterministically with a `date` that never moves.
