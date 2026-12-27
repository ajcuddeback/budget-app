# See who can sign in to your server

The **Admin** screen is the one screen in Budget Owl that is about your server rather than about
your money. It tells you what version is running, who looks after this server, and everybody who
has an account on it.

Nobody's transactions, balances or budgets appear here, whoever you are.

## Before you start

You need to be the person who looks after this server — the one who filled in **Set up Budget
Owl** and created the very first account on it. That person, and only that person, has an
**Admin** link. Being an owner of a household is not the same thing and does not give you one.

## Open the Admin screen

1. Select **More** in the menu across the top, then **Admin**, near the end of the list.

   ![The More menu open, with the Admin link near the end circled and numbered 1.](../images/see-who-can-sign-in--admin-link.png)

   The **Administration** screen opens. It has five blocks: **This instance**, **System health**,
   **Logs**, **Signing in** and **Accounts**. **System health** and **Logs** have their own
   guides: [Check your server's health](check-your-servers-health.md) and
   [Read your server's logs](read-your-servers-logs.md).

   ![The whole Administration screen, showing the This instance, System health, Logs, Signing in and Accounts blocks one under the other.](../images/see-who-can-sign-in--admin-page.png)

## What This instance tells you

The first block is four facts about the server itself. **Instance** is the word Budget Owl uses
for this installation of it — the one running on your hardware.

![The This instance block: Version 0.1.0, Set up Jun 1 2026 8:55 AM, Administrator Alex Rivera alex@example.test, Accounts 4, and under them Time zone, Live metal prices and Investment prices, both price lookups switched off.](../images/see-who-can-sign-in--instance.png)

Under the four facts are **Time zone**, described [below](#your-time-zone), **Live metal
prices** and **Investment prices**. Both price lookups are off until you turn them on, and each
says exactly what your server would send and where. See
[Turn on live metal prices](turn-on-live-metal-prices.md) and
[Turn on investment prices](turn-on-investment-prices.md).

| What it says      | What it means                                                                                          |
| ----------------- | ------------------------------------------------------------------------------------------------------ |
| **Version**       | Which version of Budget Owl this server is running. Worth quoting if you ever ask for help.            |
| **Set up**        | When the first account was created here. If it has never been recorded, it says **Not recorded**.      |
| **Administrator** | Who looks after this server — the name and email address of the one account that can open this screen. |
| **Accounts**      | How many people can sign in. This is a count of accounts, not of money.                                |

## Your time zone

**Time zone**, also in **This instance**, is the zone "today" and "this month" follow everywhere in
Budget Owl, for everybody on this server. The first time you open **Admin**, Budget Owl fills it
in from your device's time zone and says so under the list. If that isn't where your household is,
or you move, open the **Time zone** list, pick another one, such as **Europe/Paris** (zones are
grouped by region), and select **Set time zone**. It takes effect straight away.

![The Time zone part of Admin, a list showing America/New_York (UTC−05:00) and a Set time zone button.](../images/see-who-can-sign-in--time-zone.png)

On the phone, **More**, then **Admin**, has the same **Time zone** row under **This instance**.
Tap it, type to search the list, and tap the zone you want; it is saved at once.

Until a zone is chosen, Budget Owl uses UTC, so after about 7 p.m. in New York it is already
tomorrow.

## Who can sign in

The **Accounts** block lists everybody who can sign in to this server: their name, email address
and the date they joined.

![The Accounts block listing four people. Alex Rivera is tagged You, Administrator and Active; Sam Rivera and Jordan Rivera are Active; Riley Fitzgerald-Okonkwo is Disabled.](../images/see-who-can-sign-in--accounts.png)

- **You** marks your own account.
- **Administrator** marks the one account that looks after this server. Exactly one account has
  it.
- **Active** or **Disabled** says whether that person can sign in at the moment.

**This list is read-only.** The screen says so itself: _suspending or removing an account is not
something this screen does._ There is no button beside any row, and a **Disabled** account cannot
be switched back on from here.

An account is not the same as a place in your household. Somebody can have an account on this
server and see none of your money until they accept an invitation — see
[Invite someone to your household](invite-someone.md).

## Things that can go wrong

**There is no Admin link in my row of links.**
Then you are not the person who looks after this server. The link is hidden rather than shown and
refused, so this is what everybody else's screen looks like:

![The More menu as somebody who is not the administrator: Preferences, then What's new, and no Admin.](../images/see-who-can-sign-in--no-admin-link.png)

Typing the address in by hand does not get you there either — Budget Owl sends you to your
transactions instead. Ask whoever set the server up; their name is the one you will find under
**Administrator** if they show you their screen.

**I want somebody else to look after this server.**
Budget Owl has no screen for handing that over. It stays with the account that created the
server, and changing it is something done on the machine itself.

**Nobody can sign in at all.**
That is fixed at the server, not in the browser — see
[Nobody can sign in](../installing.md#nobody-can-sign-in).

## Related

- [Choose how people sign in](choose-how-people-sign-in.md)
- [Invite someone to your household](invite-someone.md)
- [See who is in your household, and change what they can do](manage-members.md)
