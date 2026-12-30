# Check your server's health

See whether your Nightjar Budget server is alright without opening a terminal: when the last backup
ran and how big it was, how full the disks are, how big the database has grown, and whether the
jobs your server runs in the background are working. The page only shows things. Nothing on it
changes anything.

## Before you start

This is for whoever runs your Nightjar Budget server: you need to be its **administrator**, the one
account that sees the **Admin** tab in **Settings**. See
[See who can sign in to your server](see-who-can-sign-in.md). Nobody else can open this page.

## Steps

1. Select **Settings** in the menu on the left, then select the **Admin** tab.

   Three tiles sit at the top: **Health**, **Last backup** and **Version**. **Health** says
   **Healthy**, or how many things are worth a look.

2. Select the **Health** tile.

   ![The tiles at the top of Admin: Health, Last backup and Version.](../images/check-your-servers-health--admin-card.png)

   The **System health** page opens. At the top it says when it was checked, and either
   _"Nothing needs a look right now."_ or a **Worth a look** note.

   ![The whole System health page: nothing needs a look, then Server, Backups, Database and Background jobs.](../images/check-your-servers-health--page.png)

   In the mobile app, the **Health** tile in **Admin** opens the same page, with the blocks one
   under the other.

   ![The System health screen in the app: nothing needs a look, then Server with the version, how long it has been running, the time zone and the database schema.](../images/check-your-servers-health--phone-health.png)

3. To check again, select **Refresh**. In the mobile app, pull the page down.

## What you'll see

- **Server**: the version of Nightjar Budget, how long the server has been running, its time zone, and
  which update to the database it has applied. **Connections key** says where the key that locks
  bank connections and reminder addresses comes from: **Kept by this server**, **From the server's
  settings file**, or **Unavailable**, when the server's log says why. The key itself is never
  shown. See [Turn on bank connections](turn-on-bank-connections.md).
- **Backups**: when the last backup finished, how big it is, and whether it's encrypted. Under
  **Disk space**, how much room the database's disk and your backup folder's disk had at that
  backup. Nightjar can't see the database's disk directly, so these figures are always from the
  last backup.

  ![The Backups block: when the last backup finished, its size, that it is encrypted, and how much disk space was free.](../images/check-your-servers-health--backups.png)

- **Database**: its size, its largest tables, and how many rows a few of them hold, such as
  **Transactions** and **Browser sign-ins**. These are counts. No amounts or names are shown.
- **Background jobs**: each job your server runs on its own, how often it runs, when it last ran,
  and how it went: **Worked**, **Off**, **Partly failed** or **Failed**. This list starts again
  each time the server restarts, so a job can say **Not run yet** for a few minutes after that.

  ![The Background jobs block: each job, how often it runs, when it last ran, and Worked or Off.](../images/check-your-servers-health--jobs.png)

## When something is worth a look

A **Worth a look** note at the top lists anything that might need you:

![A Worth a look note: the last backup is more than 2 days old, the database disk is nearly full, and net worth history did not finish its last run.](../images/check-your-servers-health--worth-a-look.png)

- **The last backup failed at a time.** This shows the moment a backup fails, not two days later.
  Under **Backups**, **Last attempt** says when it failed and why it stopped, for example
  _"The database could not be copied."_ Run `deploy/backup.sh` yourself to see the full message,
  fix what it says, and the next good backup clears the note.

  ![A Worth a look note saying the last backup failed and when, and the Backups block naming the last attempt and why it stopped.](../images/check-your-servers-health--failed.png)

- **The last backup is more than 2 days old.** Check that your nightly backup is still running,
  or run one now with `deploy/backup.sh` (see [Installing Nightjar Budget](../installing.md)).
- **A disk had less than 10% free at the last backup.** Make room before it fills up: remove old
  backups you no longer need, or give the disk more space.
- **A job did not finish its last run cleanly, or has not run when it should have.** The
  server's log says why. Open it in **Admin**, under **Logs**, with **Level** set to **Warnings and
  errors** (see [Read your server's logs](read-your-servers-logs.md)), or run
  `docker compose logs api`.

Nothing changes on its own because of a note. They're there so you hear about a problem early.

## Things that can go wrong

**It says "No backup record".**
No backup has run since your server got this page, or your backups are made some other way. Run
`deploy/backup.sh` once, then select **Refresh**: the backup and the disk space appear.

![The Backups block saying No backup record, and that disk space shows after a backup.](../images/check-your-servers-health--no-backup.png)

**It says the backup record could not be read.**
The next backup replaces the record. Run `deploy/backup.sh`, then select **Refresh**.

## Related

- [Read your server's logs](read-your-servers-logs.md): what the server did, and why something
  failed.
