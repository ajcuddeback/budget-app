# Read your server's logs

Your Nightjar Budget server keeps a log: a running list of what it did, one line each time, such as
"bank sync started" or "an import was refused". When something goes wrong, the log usually says
why. **Logs** lets you read it, search it, and download it to share when you ask someone for help,
without opening a terminal.

The log stays on your server. Nothing on this page sends it anywhere.

## Before you start

This is for whoever runs your Nightjar Budget server: you need to be its **administrator**, the one
account with an **Admin** tab in **Settings**. See
[See who can sign in to your server](see-who-can-sign-in.md). Nobody else can open Logs, including
the owners of a household.

## Open Logs

1. Select **Settings** in the menu on the left, then the **Admin** tab.

   Admin opens.

2. Find **Logs** and select **Open Logs**.

   ![The Logs card on the Admin screen, with an Open Logs button.](../images/read-your-servers-logs--admin-card.png)

   The **Logs** page opens. It has four blocks: **Filters**, **Entries**, **Download** and
   **Log settings**. **Entries** lists the last 14 days, newest first, and says how many there are.

   ![The whole Logs page: Filters, the list of entries newest first, Download, and Log settings.](../images/read-your-servers-logs--page.png)

Each line in **Entries** shows when it happened, how serious it is, which part of Nightjar Budget it
came from, and the start of the message:

- **Error**: something failed.
- **Warning**: something didn't go as planned, but the server carried on.
- **Info**: an ordinary event, such as a sync finishing.
- **Debug** and **Trace**: extra detail, only there while you've turned it on (see
  [Turn on more detail for a while](#turn-on-more-detail-for-a-while)).

The messages are written for whoever looks after the software, so most of a line can look like
code. You don't need to understand it all. The time, the level and the area are often enough to
know whether something went wrong, and when.

## Find something

Use the four boxes under **Filters**. The list changes as soon as you pick something.

1. In **Time**, choose how far back to look: **Last hour**, **Last 24 hours**, **Last 14 days**,
   **Last 30 days** or **Last 90 days**.

2. In **Level**, choose **Warnings and errors** to see only what went wrong.

   You can also choose **Errors only**, **Info and above**, **Debug and above**, or **Everything**.

3. In **Area**, choose the part of Nightjar Budget you're asking about, such as **Bank sync**,
   **Imports** or **Sign-in and accounts**.

   **Server software** is the programs Nightjar Budget runs on, such as its web server. **Other
   Nightjar Budget** is anything that doesn't belong to a named area.

4. In **Search**, type a word from the message, such as `refused` or `timeout`.

   **Entries** shows only the lines that match all four, and the count above them changes.

   ![Filters set to Last 14 days, Warnings and errors, and Bank sync, leaving one warning in the list.](../images/read-your-servers-logs--filtered.png)

If **Entries** says _"Nothing logged in this time."_, nothing matches. Choose a longer time, or
**Everything** and **All areas**. When there are more than 50 lines, **Newer** and **Older** under
the list take you through them.

## Open an entry

1. Select a line in **Entries**.

   The **Log entry** box opens with the whole message. When something failed, **Error details**
   shows what went wrong underneath. Then come **Time**, **Level**, **Area**, **Logger**, **Thread**
   and **Request id**.

   ![One log entry: the message, Error details, then Time, Level, Area, Logger, Thread and Request id, with Show everything from this request and Close.](../images/read-your-servers-logs--entry.png)

2. Select **Show everything from this request**.

   The box closes. **Entries** now shows every line from the same moment of work, such as one bank
   sync from start to finish, or one save that failed. The filters go back to **Everything** and
   **All areas** over the **Last 90 days**, so nothing from it is hidden, and **Showing one
   request** appears under them.

   ![Showing one request, with a Clear button: the three lines of one bank sync run, and the filters back to Everything and All areas.](../images/read-your-servers-logs--one-request.png)

3. To go back to the whole log, select **Clear** beside **Showing one request**.

To close an entry without doing anything, select **Close**.

**If someone in your household saw an error with a code in it**, that code is often the **Request
id**. Open any line from around that time and compare its **Request id**. When it matches, select
**Show everything from this request** to see the whole story.

## Download the log to share it

When you ask someone for help, for example in a bug report, they'll often want to see the log.

1. Set **Filters** to what you want to share. For example, **Last 24 hours** and **Bank sync**, or
   **Showing one request** for a single problem.

2. Under **Download**, select **Text file** or **JSON file**.

   ![The Download card: Downloads what the filters show, up to 5,000 entries, with Text file and JSON file buttons.](../images/read-your-servers-logs--download.png)

   Your browser saves the file. It holds what the filters show, newest first, up to 5,000 lines.
   If there were more, the page says _"Only the newest 5,000 entries were included."_ Narrow the
   filters to get the part you need.

   Each download is noted under **Changes to logging** (see
   [See who changed logging](#see-who-changed-logging)): who downloaded, when, and as which kind of
   file. What you searched for is never noted.

**Text file** is easy to read and paste into a message. **JSON file** is for someone who wants to
search the file with their own tools. Choose **Text file** if you're not sure.

**What's in the file.** Nightjar Budget writes its log so that it holds no names, email addresses,
amounts, payees or account names, and it removes passwords and keys before anything is saved. It
can still show how your server is set up, when things happened, and the address of your bank
connection service. **Only share it with people you trust**, and look through it before you send it.

## Turn on more detail for a while

Normally the log keeps ordinary events, warnings and errors. When you're chasing a problem, for
example a bank sync that keeps leaving something out, you can ask one part of Nightjar Budget to say
more. It switches itself back off, so you don't have to remember.

1. Under **Log settings**, find **Detail**.

   Each row is one area, with its level now underneath its name, such as **Info**. **The whole
   app** sets every area at once.

2. In the row for the area you're asking about, choose **Debug** in the box on the right.

   The box offers **Info**, **Debug** and **Trace**. **Info** is normal.

   A second box appears, set to **24 hours**, with an **Apply** button.

3. If you want it on for less time, choose **1 hour** or **4 hours** in the second box.

   ![The Detail block: Bank sync at Debug until a time, then back to normal, and Imports with Debug chosen, 24 hours and an Apply button.](../images/read-your-servers-logs--detail.png)

4. Select **Apply**.

   _"Saved."_ appears under the list. Under the area's name, it now says when the extra detail ends,
   for example _"Debug until Aug 21, 2026, 12:00 PM, then back to normal"_.

5. Do the thing that goes wrong again, such as **Sync now**, then look in **Entries**.

   The new lines marked **Debug** say more about what happened and why.

To switch it off early, select **Back to normal** in that row.

**Trace** says even more than **Debug** and switches itself off the same way.

There's no setting quieter than **Info**. The lines that say who signed in, and who changed these
settings or downloaded the log, are always kept, whatever you choose here.

## Choose how long logs are kept

The log keeps the last **14 days** unless you change it. Older lines are deleted on their own.

1. Under **Log settings**, find **Keep logs for**.

2. In **Days**, type a number from 1 to 90.

3. Select **Save**.

   _"Saved. Logs are kept for 30 days."_ appears, with the number you chose.

   ![Keep logs for 30 days, saved, then Storage: entries stored, the oldest entry, the space used and the most entries kept.](../images/read-your-servers-logs--keep-and-storage.png)

Keeping more days uses more space. **Storage**, under it, shows how much the log holds now:
**Entries stored**, the **Oldest entry**, the **Space used**, and **Most entries kept**. That last
one is a limit: when the log reaches it, the oldest lines are deleted first, even if they're newer
than your number of days. Lines that say who signed in, or who changed logging, are the exception:
they stay for your number of days, however full the log gets. If the server is very busy for a
moment, it may skip some lines rather than slow down. When that happens, **Entries skipped while
busy** shows how many.

## See who changed logging

At the bottom of **Log settings**, **Changes to logging** lists the newest changes, newest first:
each time someone turned on more detail or put it back to normal, changed how many days logs are
kept, or downloaded the log.

Each line says what changed, such as **Bank sync set to Debug** or **Logs kept for 30 days**, and
under it who did it and when. **You** means you. **A removed account** means the person who did it
no longer has an account on this server.

Nightjar Budget keeps this list for a year, apart from the log itself, so it's still there after the
log's own lines are deleted. Nobody can change or clear it from Nightjar. If nobody has changed
anything yet, it says _"No changes yet."_

## In the mobile app

The mobile app has the same page: select **More**, then **Admin**, then **Open Logs** under **Logs**.

![The Logs screen in the app: the filter button, Download and Log settings along the top, Last 14 days, and three entries.](../images/read-your-servers-logs--phone-logs.png)

- The filters are behind the funnel button at the top. Choose **Time**, **Level**, **Area** and
  **Search** there, then select **Apply**. What you chose shows above the list.
- Tap a line to open it, with the same **Show everything from this request** button.

  ![A log entry in the app: Message, Error details, Time, Level, Area, Logger, Thread and Request id, then Show everything from this request.](../images/read-your-servers-logs--phone-entry.png)

- **Download** at the top offers **Text file** and **JSON file**, and opens your phone's share menu,
  so you can send the file or save it.
- **Log settings** at the top has **Detail**, **Keep logs for**, **Storage** and **Changes to
  logging**, the same as on the web.
- Pull the list down to check for new lines.

If the app says _"This server doesn't have Logs yet. Update it to the latest release."_, your
server is older than your app. Update the server (see [Installing Nightjar Budget](../installing.md)).

## Things that can go wrong

**I can't see Logs on the Admin screen, or I can't see Admin at all.**
Only the server's administrator can. Being the owner of a household isn't enough. See
[See who can sign in to your server](see-who-can-sign-in.md).

**The log starts only a few minutes ago.**
The log keeps lines from when Nightjar Budget started on this version. The first seconds of every start,
and anything from before you updated, are only in the server's own log:
`docker compose logs api`.

**_"Couldn't load the logs. Try again."_**
Select **Try again**. If it keeps happening, check [your server's health](check-your-servers-health.md).

**_"Another download is still running. Try again in a moment."_**
Your server makes one download at a time, and another one hasn't finished. Wait a few seconds, then
select **Text file** or **JSON file** again.

**_"Someone else changed this. The latest is shown."_ under Keep logs for.**
Someone changed the number of days on another screen at the same time. The box now shows theirs.
Type your number again and select **Save**.

**I turned on Debug and nothing new appeared.**
Debug only adds lines when that part of Nightjar Budget runs. Do the thing again, such as a bank sync
or an import, then look in **Entries** with **Level** set to **Everything**.

## Related

- [Check your server's health](check-your-servers-health.md): backups, disk space and the jobs
  your server runs on its own.
- [See who can sign in to your server](see-who-can-sign-in.md): the Admin screen.
- [Sync your bank and check balances](sync-your-bank-and-check-balances.md): when a sync leaves
  something out.
