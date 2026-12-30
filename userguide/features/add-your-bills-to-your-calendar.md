# Add your bills and paydays to your calendar

A private calendar link puts your household's bills, debt payments and paydays in the calendar app
you already use: Google Calendar, Apple Calendar, Outlook or your iPhone's calendar. They show as
all-day events, like _"Rent due"_ or _"Payday: Acme salary"_, from last month to a year ahead, and
your calendar keeps them up to date by itself.

## Before you start

Your server's administrator turns calendar links on first. Until they do, **Preferences** says
_"Your server's administrator hasn't turned calendar links on."_ If that is you, see
[Turn on calendar links](#turn-on-calendar-links-for-everyone) below.

Read this before you make a link:

- **Anyone who has the link can see what it shows, with no sign-in.** Treat it like a password:
  don't post it or send it to anyone.
- **Google, Apple or Microsoft keep a copy** of what it shows once you add it to their calendar.
- It shows the names and dates of bills and paydays, and amounts only if you ask for them. It
  never shows account names, account numbers or balances.
- If your server's address starts with `http://` rather than `https://`, the card warns you that
  your calendar app will fetch the link unencrypted, so anyone on the network between them could
  read it.

## Steps

1. Select **Settings** in the menu on the left, then under **Reminders and calendars** select
   **Calendar feed**.

   On your phone, go to **More**, then **Preferences**, and under **Reminders and calendars** select
   **Calendar feed**.

   ![The Calendar link card on the Calendar feed page: who can read a link, the Include amounts tick box, and the Make a calendar link button.](../images/add-your-bills-to-your-calendar--none.png)

   ![The Calendar link part of Preferences on the phone, before a link is made: who can read a link, the Include amounts in event titles tick box, and the Make a calendar link button.](../images/add-your-bills-to-your-calendar--phone-none.png)

2. If you want amounts in the event titles, tick **Include amounts in event titles**.

   Left unticked, titles say only what is due, like _"Rent due"_. Ticked, they read like
   _"Rent due · $1,450.00"_. You can't change this later without making a new link.

3. Select **Make a calendar link**.

   Your link appears, with _"Here is your link. It's shown only now, so copy it before you
   leave."_ Nightjar Budget can't show it to you again.

   ![A new calendar link, shown once with a Copy link button and how to add it to Google, Apple, Outlook or an iPhone.](../images/add-your-bills-to-your-calendar--made.png)

4. Select **Copy link**.

   On the web, _"Copied."_ appears beside the button. If your browser won't copy, the link is
   selected so you can copy it with your keyboard.

   ![A new calendar link on the phone, with Copy link and how to add it to an iPhone, Google, Apple or Outlook.](../images/add-your-bills-to-your-calendar--phone-made.png)

5. Add it to your calendar app, as the screen says:

   - **Google Calendar:** Other calendars, then **+**, then **From URL**. Paste the link.
   - **Apple Calendar:** File, then **New Calendar Subscription**. Paste the link.
   - **Outlook:** Add calendar, then **Subscribe from web**. Paste the link.
   - **iPhone:** Settings, Calendar, Accounts, Add Account, Other, **Add Subscribed Calendar**.

## What you'll see

Your bills and paydays appear in your calendar as all-day events. A bill you've marked paid reads
_"Rent paid"_; a bill that pays a debt reads _"Car loan payment due"_. Calendar apps check for
changes every few hours, so a new bill or a paid one shows up there later, not straight away.

Back in **Preferences**, the **Calendar link** card shows when you made the link, when a calendar
last read it, and whether it shows amounts. The link itself is never shown again.

## Make a new link, or turn yours off

If you've lost track of where you pasted your link, or think someone else has it:

- Select **Make a new link**, then **Make a new link** again to confirm. Your old link stops
  working at once, and any calendar using it stops updating. Add the new one to your calendar.
- Or select **Turn off link**, then **Turn off link** to confirm. You'll see _"Your calendar link
  is off."_

You have one link at a time. Changing your password turns your link off, and so does leaving the
household or being removed from it: make a new one and add it again.

## Turn on calendar links for everyone

This is for whoever runs your Nightjar Budget server, the one account with an **Admin** tab in **Settings**.

1. Select **Settings** in the menu on the left, then select the **Admin** tab.

2. Select **Optional features**.

   The list opens. Its heading says how many optional features are on, for example
   **Optional features (all off)**.

3. Find **Calendar links**.

   It says what a link lets anyone who has it read, and that your server sends nothing itself:
   calendar apps come to it.

   ![The Calendar links part of Admin, switched off, saying what a link lets anyone who has it read.](../images/add-your-bills-to-your-calendar--admin-off.png)

4. Select **Turn on calendar links**.

   You'll see _"Calendar links are on. Members make theirs in Preferences."_

Turning calendar links off later ends every member's link for good. If you turn them back on,
everyone makes a new one.

## Things that can go wrong

**Google Calendar or Outlook says it can't add the calendar, or never shows any events.**
Google and Outlook read the link from the internet, so your server must be reachable from outside
your home. If it isn't, use a calendar app on your phone or computer that reads the link itself,
such as Apple Calendar or your iPhone's calendar on your home network.

**My calendar stopped updating.**
Your link was turned off: you made a new one, turned it off, changed your password, were removed
from the household, or your administrator turned calendar links off. Make a new link in **Preferences** and add it again.

**There's no Make a calendar link button.**
Your administrator hasn't turned calendar links on. Ask them.

## Related

- [Add a bill](add-a-bill.md)
- [Add your income](add-your-income.md)
- [Stop a bill on a date](stop-a-bill-on-a-date.md)
