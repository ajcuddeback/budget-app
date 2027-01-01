# Changelog

What changed in each version of Nightjar Budget, newest first, for the person who runs it. The format
follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/); version numbers follow
[Semantic Versioning](https://semver.org/). `deploy/upgrade.sh` prints the sections that are new
to you after an upgrade.

Settings → Admin → This server shows the version your server runs. A number such as `0.2.0+1a2b3c4` means
a build from between two releases: version 0.2.0 plus the changes made since, up to commit
`1a2b3c4`.

## [Unreleased]

### Fixed

- **Edit and Delete are right on a transaction**, not hidden behind Split, tags or a note.
- **One name for marking a bill paid**: Mark paid, everywhere.
- **Tidier screens**: buttons in the same order, no doubled labels, and no green tick when you went over.

## [0.12.0] - 2027-01-01

### What's new

- **Bills can repeat every few months**, like every 3 or 6, and irregular bills show in your list until you pay them.

### Fixed

- **A goal links only real money into or out of its account**, at that amount, so linking a purchase or a larger withdrawal can't make what's left look bigger.
- **You can change a goal's monthly amount when you edit it.**
- **A loan paid by a yearly bill that covers it** no longer takes its minimum off what's left in the months the bill isn't due.

## [0.11.0] - 2026-12-30

### What's new

- **Home is charts first.** A bar shows where this month's money goes and what's left, with a two-week timeline and bars for goals, envelopes and cards.

### Fixed

- **Upgrading no longer fills your server's disk.** It clears out old build files after each good upgrade, and stops safely before starting if space is low.
- **A bank deposit can always be matched to your paycheck**, even when it's more or less than planned, or the paycheck was already marked received.
- **Moves between your own accounts count as transfers**, including overdraft cover and card payments, so they no longer count as spending. The exact amount is listed first when you pair by hand.

## [0.10.1] - 2026-12-30

### What's new

- **A card you track by hand can follow your bank's card**, so it shows once. Any debt can be removed from the plan and put back.

## [0.10.0] - 2026-12-29

### What's new

- **Budget Owl is now called Nightjar Budget.** Your data, server and sign-in stay exactly the same.
- **The phone app is now Nightjar.** Install it once as a new app, sign in, then remove Budget Owl: the user guide's "Move to the Nightjar app" page shows how.
- **A new app icon and a new mascot**: a little nightjar under a coin moon, for Nightjar Budget, on the web and on phones.

## [0.9.2] - 2026-12-29

### What's new

- **One place for all your rules**, in More: what gets a category, which charges pay a bill, and bank answers, with what each matched lately. (#196)
- **Card reminders can name the card.** Turn on Name the card in reminders on your phone to see which card it is. Amounts never show.
- **Moving to Nightjar Budget.** Once your server becomes Nightjar Budget, this phone app says so and shows how to switch to the new app.

### Fixed

- **One paycheck, its own amount.** Changing a paycheck starts from the amount you set or received for that date, not the usual amount.

## [0.9.1] - 2026-12-29

### What's new

- **No more empty gaps on a wide screen.** Bills & income shows how much is paid, Home compares this month's spending with last month's, and other pages close their gaps.
- **Transactions says when your banks last synced**, and a transaction from your bank names its bank and says what it's waiting for.
- **Things you own shows its charts first again**, then everything grouped by type, with a chip to jump to each type and long groups folded away.
- **Card reminders on your phone are tidier:** one per card instead of one per purchase, stacked together, naming the card if you include names in notifications.
- **Accounts are sorted into tabs by type**: Cash & savings, Credit cards, Loans and Investments, each showing what matters for that kind, like a card's limit and due day or a loan's payoff date.

## [0.9.0] - 2026-12-29

### What's new

- **A fresh, warmer look** on the web and the phone: softer colours, friendlier lettering, and a clear red for anything over budget or overdue. (#180)
- **Accounts and Bills & income, rearranged.** Accounts are grouped by linked, kept by hand and what you owe; bills show what's still to pay, what's paid and what's coming in. (#180)
- **Everything is easier to find.** Home, Transactions, Budget, Accounts and Plans sit in a sidebar or a bar along the bottom, and a badge counts what needs you. (#180)
- **A new Home and a Needs you page**: Home tells you in one sentence how the month is going, and every question Budget Owl has for you is in one place, answered in one tap. (#180)
- **Transactions read like a timeline.** Each day is one card, each row says the one thing that matters, and a tap opens everything you can do with it. (#180)
- **Budget shows what's still free this month,** your envelopes as jars that empty as you spend, and a one-tap fix when one goes over. (#180)
- **Plans, simpler to read.** Goals, the Debt plan and What if… show your debt-free date, each goal's progress and a scenario's difference at a glance. (#180)
- **Net worth, the things you own, Insights, the weekly check-in and Banks are redone** in the new look, simpler to read, with each check-in answer saying what money it moves. (#180)
- **Settings, sign-in and setup are simpler.** Preferences, Household and Admin share one Settings page, setup takes three short steps, and you can change your password. (#180)
- **Changing someone's role asks first**, and says what the new role can do. (#180)
- **Admin's optional features are folded away** under one line that says how many are on. (#180)

### Fixed

- **I've paid it on the Debt plan** now counts toward the planned extra you tapped, not the month's first. (#186)
- **Leave it on Budget, and the account you paid with last, are forgotten when you sign out** or your session ends. (#189)
- **Confirm buttons are red only when something is deleted or removed**; other questions use the usual button. (#189)
- **Choosing a payee from search** shows that payee's transactions alone, even when two names look alike. (#189)
- **The check-in's Remember these shops switch** now says which shops it remembers. (#189)
- **Searches no longer show up in the server's access log**, so payee names you look for stay private. (#189)

## [0.8.3] - 2026-12-28

### Fixed

- **Linking a bank payment to a bill pays the right date and the loan behind it.** It goes on the nearest open date, at what you really paid. (#190)
- **A remembered payee marks a bill paid only at that bill's amount.** One shop can charge for several things, and any other amount is asked about. (#190)
- **A loan paid every week or two is paid down for each payment, and the screen says what was recorded.** When it is unclear whether a payment is one you typed, Needs you asks. (#190)
- **A payment you type on a loan is matched to its bill date once, when you save it.** If two dates are open, it asks which one, and nothing changes the answer later. (#190)

### Upgrading

- **Nothing you linked before changes on its own.** If a bank payment sits on the wrong bill date, unlink it and link it again. (#190)

## [0.8.2] - 2026-12-27

### What's new

- **See charges still pending at your bank.** A linked account or card lists them, and never counts them until they post. (#184)
- **New transactions from your bank are marked New**, and the account says how many came in and which day they were filed under. (#184)
- **Know when your bank has gone quiet.** If it sends nothing new for a day and a half, the account and Bank connections say so. (#184)
- **See what your server has been doing.** Admin → Logs shows its recent activity, can add more detail for a while, and keeps a year's record of who changed it. Nothing leaves your server. (#185)

### Fixed

- **"Why they differ" counts pending charges**, and "Use the bank's balance" warns you before it would count them twice. (#184)
- **Bank rows left out by Sync from are counted**, so the account tells "nothing new yet" apart from "left out". (#184)
- **One unreadable row from your bank no longer stops the rest of a sync.** (#184)

### Upgrading

- **Your next sync fills in pending charges.** Nothing already in your transactions is marked New. (#184)

## [0.8.1] - 2026-12-26

### What's new

- **Card payments count toward your planned extra.** Pay a card has a switch for it, and Budget Owl asks about a card payment it sees from your bank. (#172)
- **Budget Owl asks when it isn't sure.** It asks before counting a bank payment twice and which due date a payment is for, and each answer says what it did, with Undo. (#176)
- **"Was this a payment to your card?"** For a card you keep by hand, say yes and the card is paid, without counting the money as spending. (#176)
- **Keep a loan your bank can't sync.** A new help page shows how, from paying it out of checking to never counting it twice. (#176)
- **Find a home's or car's estimate.** Assets shows a one-line way in on each, a car's details are in Edit too, and a home's form says your address is never needed or sent. (#173)
- **See when Budget Owl last checked with your bank.** Every figure from your bank, loans included, says which day the bank's figure is from and when it last checked. (#174)
- **If your bank can't be reached, it says so.** Every figure from it says so plainly, and Bank connections shows when the next automatic check is. (#174)
- **Kept by you.** Accounts and debts that aren't connected to your bank say so, and what keeps them current. (#174)

### Fixed

- **A loan your bank pays is paid down once, never twice.** A bill marked paid pays its loan down, a payment logged a few days late counts for its due date, and "No, it's extra" stays extra. (#176)
- **A loan payment is never lost or counted again.** Logging one marks its bill paid, or asks if that date is paid already. Deleting or moving it keeps your bank's payment. (#176)
- **Fixing a payment's amount in Transactions fixes what it paid**, the bill, loan, paycheck or goal, so they always agree with your account. (#176)
- **Paying a card pays the card.** Money moved into a card, or paid from Log a payment or Pay extra, pays its balance, purchases and bill. Its bill's Mark paid points you to Pay a card. (#176)
- **Net worth and the debt chart count everything.** A loan held at a checking or savings account counts in net worth again, and Paid each month includes your cards. (#176)
- **Bills and loans behave.** A card's bill is no longer marked paid by its statement name or offers the loan box, an estimate no longer jumps up, and the check-in ticks the loan box for you. (#176)

### Upgrading

- **A loan bill your bank marks paid now pays down the loan by itself.** If you also logged that payment on the loan's page, stop: Budget Owl asks before recording a second one. (#176)
- **A loan you keep by hand may show a little less owed.** Its estimate now counts the minimum as paid in every month you didn't log. If it's off, set the balance from your statement. (#176)

## [0.8.0] - 2026-12-25

### What's new

- **Budget Owl matches your bank for you.** Card payments, transfers and bills pair up, any payment can count toward a debt, and it asks "Same one?" if an amount changes. (#162, #163, #166, #170)
- **Split a transaction across categories**, such as one shop that was part groceries and part household, and **tag transactions** with your own labels to find and total them later. (#96)
- **No more paying a bill twice.** A new transaction picks the bill it matches by name or rule, and Mark paid and Received offer a payment you already recorded. (#115)
- **Card reminders.** When a card charge has been unpaid for 5 days, the phone app reminds you once, with nothing to set up. Turn it off in Preferences, under Notifications. (#23)
- **Later months follow your debt plan.** Once a debt is paid off, later months leave it and its bill out, in What's left and the Planner. (#84)
- **See a scenario over the next 12 months.** The Planner now shows What's left for each of the next 12 months, with and without your changes, and when each would be debt-free. (#86)
- **A tidier menu on the web.** Like the phone: Home, Transactions, Budget, Accounts and More, where the Planner lives. A scenario opens on its figures. (#91)
- Money you move to or from an investment is no longer counted as spending or income, and each investment shows how much you've put in and how much it has grown. (#161)
- A loan from your bank can now be linked to its debt, and its balance updates when your bank syncs. (#165)
- Each bank-linked account shows when its balance differs from your bank's, and why. (#166)
- Bank connections now have an on/off switch in Admin, on the web and your phone, and no longer need a key added to the server's settings file. (#158)

### Fixed

- Invitation links are no longer written to the server's logs, even when detailed logging is on. (#157)
- Linking a bank now says why it failed, instead of always saying SimpleFIN couldn't be reached. (#159)
- When a sale or a deleted entry would leave a metal or an investment below zero, the message says how much you'd be short and on which day. (#90)
- An investment holding's first entry reads "Owned before" its date, as a metal's does, rather than saying you bought it that day. (#90)
- Entering a balance now says "Money in it" or "Below zero", and on a card "I owe this", instead of accounting terms.

### Upgrading

- Upgrade the server before the phones: the new phone app relies on what the new server sends.
- If your settings file already has a bank connections key, it still wins: nothing changes, and banks you linked keep syncing.
- Otherwise the server makes its own key the first time it starts, and an administrator turns bank connections on in Admin.
- The server keeps that key in a storage area of its own that backups leave out on purpose. Moving to a new machine means reconnecting banks, or copying the key across.
- If you set BUDGETOWL_SIMPLEFIN_HOSTS, your list of SimpleFIN servers is now used; before, it was ignored and the usual SimpleFIN servers were used.
- The web server's log now shows [redacted] in place of invitation links, and still never logs calendar links.
- The server now refuses to start with `BCRYPT_STRENGTH` below 12, which weakens stored passwords. The upgrade script checks first and stops, changing nothing; remove that setting.
- Passwords saved while that setting was lower keep working, and are stored more strongly the next time each person signs in.

## [0.7.0] - 2026-12-24

### What's new

- **Link your bank.** Connect it through SimpleFIN, on the web or your phone, and new transactions arrive by themselves. A payment the bank already brought in can be used instead of adding it again.
- **Record cash back from your credit cards**, as a credit on the card or money into an account, and see what each card earned this year and last.
- **Track your investments.** Add the funds and shares an investment holds and its value follows their prices, or let your linked bank keep it up to date.
- **Bills can end on a date**, like a gym that stops in June, and the Planner can try a bill that changes or stops from a date.
- **Card limits and interest tips.** A card shows how much of its limit you've used, and Budget suggests paying before the due date to avoid interest. (#64, #31)
- **Where you went over.** When a month goes over, Budget and Home say which account the extra came out of, and which card it sits on. (#30)
- **Bills and paydays in your calendar.** Make a private calendar link in Preferences, on the web or your phone, once your administrator turns calendar links on. (#153)
- Admin has a new System health page: your last backup and whether it failed, how full your disks are, and whether background tasks ran.
- **Home and car values that keep up.** A home can follow local house prices and a car can be estimated from what you paid. A value you type always wins. (#150, #151, #63)
- **Rules file and rename new rows** from your bank or an imported file, so they arrive in the right category with a cleaner name. Check-in "always file here" choices count too. (#97)
- **Looks like a bill.** Bills & Income points out charges that come regularly with no bill, and lets you add one, link it to a bill you have, or say it isn't a bill. (#98)
- **Reminders on your phone.** Get a nudge before a bill or debt payment is due, or when bank sync needs you, through your own ntfy server or a webhook. Names and amounts stay out unless asked. (#152)

### Fixed

- **Value over time** on Assets shows a new value as soon as you save it, without reloading the page.
- You can enter an overdrawn or in-credit balance on any keyboard, a card asks what you owe, and a new account from your bank asks the same way. (#147)
- Marking a debt's bill unpaid, or deleting a payment the weekly check-in made, now takes that payment off the debt.
- A paycheck marked received without its deposit can be linked to it later, and a debt balance with a mistyped date can be removed. (#116, #74)
- Includes a security fix from the framework Budget Owl is built on, which could let some requests skip a permission check.
- Taking money out of a goal says when it moves another account, the debt plan names the right debt in a payoff month, and a few rare errors are gone. (#93, #146, #78, #149)

### Upgrading

- Upgrade the server first, then the phones. The new features show on a phone only once its server has them.
- Bank linking and reminders need a secret key on your server, which upgrading adds to your settings file. Keep a copy of that file.
- House prices, car lookups, reminders and calendar links are all off until an administrator turns them on in Admin.
- Your existing check-in "always file here" choices become rules, in the same order, and work as before.

## [0.6.11] - 2026-12-22

### What's new

- **A security update.** The web server inside Budget Owl is patched. Nothing changes in how it works.

### Fixed

- A planned extra payment left to the plan can't be more than the debt it pays that month still owes.
- The planned extra window shows what the debt will still owe that month after your minimums, plan payments and other extras.

### Upgrading

- Update the server soon: this fixes a serious flaw in the web server inside Budget Owl. There is no database change.
- Update the phone too: a phone a release behind applies the new limit but still describes it as clearing every debt.
- A security fix for the tools that build the web app. Nothing changes in how it works.

## [0.6.10] - 2026-12-19

### What's new

- **Spending by category on Home.** A bar for each of your biggest spending categories this month, with last month's total beside it. (#142)

### Upgrading

- Nothing to do. There is no database change, and a phone a release behind keeps working.

## [0.6.9] - 2026-12-19

### What's new

- **Correct balance.** Make an account match your bank in one step. A labelled correction is added, and deleting it undoes it. (#133)
- **Goals in the planner.** The planner lists your goals. A scenario can change or pause one from a month, and you see what you'd have left. (#136)

### Fixed

- Planning an extra payment for a later month now names the debt it will pay that month, not today's. (#134)
- In the planner, removing a bill that pays a debt now takes that debt's payment out too, so you see what you would have left without it. (#135)

### Upgrading

- One small database change adds the balance correction marker. Nothing you have changes.
- Update the server before the phone. A phone a release behind shows a correction as a plain entry with no payee.
- A phone a release behind can't open a planner scenario that changes a goal. Update the phone too.
- One more small database change lets a planner scenario change a goal. Nothing you have changes.
- The project can now make its own promo video. Nothing changes in the app.

## [0.6.8] - 2026-12-17

### What's new

- **A planned extra payment can't be more than the debt still owes that month.** The form says how much you can plan. (#128)
- When you plan a month, debts already paid off by then are left out of the list. (#128)
- **You can add several one-time incomes with the same name**, like a Bonus each quarter. Each shows its date. (#129)

### Upgrading

- One small database change lets one-time incomes share a name. Nothing you have changes.
- Planned extras you already saved stay as they are, even if they are over the new limit. Changing one has to fit.
- Update the server before the phone. A phone a release behind keeps working without the limit hints.

## [0.6.7] - 2026-12-16

### What's new

- **Marking a debt's bill paid can record the debt payment too.** A ticked _Also record this against_ box moves the debt's balance and history. (#127)
- Marking that bill unpaid again takes back only the debt payment it recorded. (#127)

### Upgrading

- No data change. The server accepts one new optional field, so update the server before the phone. A phone a release behind marks bills paid as before.
- Bills you already marked paid are not changed. To record one, mark it unpaid and then paid with the box ticked, or use _Add a past payment_ on the debt.
- A security fix for the tools that build the web app. Nothing changes in how it works.

## [0.6.6] - 2026-12-15

### What's new

- **Planned extra debt payments can be changed or removed from Budget and the Debt plan page**, including Let the plan decide ones. (#124)
- **A debt's balance chart shows your planned extra payments** as an _In your plan_ line. _Gone by_ still uses your regular payment. (#126)

### Upgrading

- No data change. The server adds one optional field to a debt's details (`inYourPlan`), so update the server before the phone. A phone a release behind keeps working and doesn't show the new line.
- Two server tests that failed now and then by chance no longer do. (#117)

## [0.6.5] - 2026-12-12

### What's new

- **Share a statement file from your bank app to Budget Owl** on your phone, and it opens in Import. You still choose the account and confirm. (#119)

### Upgrading

- Phone app only; no server or data change. Update the phone app to get it.
- The project's front page (README) now describes Budget Owl as it is today.

## [0.6.4] - 2026-12-11

### What's new

- **Pick the bill a transaction pays as you fill it in.** Saving records it and links it. (#115)
- **The "Is this a bill?" question after saving is gone.** Link to a bill is still on each transaction. (#115)
- **Mark paid records a payment or links one you already entered**, on Budget and in the weekly check-in. (#115)
- **Bills marked paid with nothing recorded can be linked later**, and are not counted twice. (#115)
- **A warning before you save a transaction you already recorded.** (#115)

### Upgrading

- Upgrade the server before the phone app.
- One additive data change for the weekly check-in. Existing answers keep their meaning.
- Linking a transfer or a foreign-currency deposit to a paycheck is now refused, as it already was for bills.

## [0.6.3] - 2026-12-10

### What's new

- **Is this a bill?** Recording a transaction asks which bill or paycheck it was, and marks it paid or received. (#112)
- **Bills tick themselves off.** Once you remember a payee, its charges mark the bill paid when entered or imported. (#112)
- **Use a transaction already recorded.** Mark a bill paid with a payment that is already in your transactions. (#112)

### Fixed

- **What's left counts what isn't linked.** A category no longer hides spending, and a refund no longer lowers it. (#111)

### Upgrading

- Upgrade the server before the phone app.
- Two additive changes to your data. Nothing you already have changes meaning.
- What's left may be lower after the upgrade. Link purchases to their envelope or bill to bring it back.
- Charges that match a payee you already remembered will start marking bills paid as they arrive.

## [0.6.2] - 2026-12-07

### What's new

- **Buy and sell.** The metal button and page that said Holding now say Buy and sell. Sell and Add more pick your account when only one fits. (#105)

### Fixed

- What's left now goes down when you spend more than an envelope holds, or spend money that no bill, envelope or goal covers. Transfers and card payments do not count. (#108)
- A sale that is too big now shows one message, not two. In the Sold list, tap an item's name to see its history. (#105)
- Saving a payment twice on a bad connection no longer records it twice, on the web and on the phone. (#55)

### Upgrading

- Upgrade the server before the phone app.
- One additive change to your data. After it, nothing you see changes.
- The phone sends its retry protection only to a 0.6.2 server.
- If you spent past your plan this month, What's left is lower after the upgrade. Nothing in your data changes.

## [0.6.1] - 2026-12-05

### What's new

- **Assets in tabs.** Assets has a tab for each kind you hold (Metals, Property, Vehicles, Other), each with its total and a chart of value over time. (#101)
- **Value history.** Homes, vehicles and other things you own keep every value you give them, so you can add a past value and see how they changed over time. (#102)
- **One-time income and bills.** Add a bonus, a refund or a one-off bill that counts in its own month only. (#104)
- **Sell and Add more.** Sell some or all of a metal, or a whole home, vehicle or other item, into an account you choose. Say what you paid, and from where, when you add more. (#103)

### Fixed

- Undoing a bill or envelope payment no longer deletes a transaction your bank has matched. (#92)

### Upgrading

- Upgrade the server before the phone app.
- The changes to your data are additive, and nothing you see changes.
- Existing metal entries show in History with no price and no account. You can set what you paid on the opening entry.
- Every value you have already entered for a home or a car becomes the first point of its history.

## [0.6.0] - 2026-12-04

### What's new

- **Assets, tidier.** Metals over time now comes first, each metal folds into one row with its count and total, and gold, silver, platinum and palladium each keep their own colour. (#100)
- **Planner.** Try changes to your bills, income and envelopes for any month, side by side with your real plan, then apply the ones you like. (#54)
- **Money that moves now moves your accounts.** A paycheck marked received lands in its account, and paying a debt or taking money out of a goal comes out of one. (#87, #88, #89)
- **Pay a card.** Pay one or more credit cards at once. The card's debt and bill update with it. (#66)
- **Smarter imports.** Budget Owl asks before matching a statement row to one you entered by hand, and spots credit card payments. (#57, #65)
- **Planned extra payments.** Plan a one-off extra debt payment for a month, like a bonus or a third paycheck. (#68)
- **Debt progress.** The debt plan shows your real debt next to the plan, with a Today line. (#73)
- **Net worth over time.** A chart of your net worth by day. (#69)
- **Metals over time.** A chart of what your metals were worth, with Bought and Sold entries. (#80)
- **Tidier debt pages.** Each debt is split into tabs. (#59)
- **Less text.** Shorter hints, with the details behind a small ⓘ button. (#60)

### Fixed

- Changing a bill's amount or a debt's rate no longer rewrites past months. (#61)
- Impossible transaction dates, such as the year 1800, are refused. (#69)

### Upgrading

- Upgrade the server before the phone app.
- Your data stays as it was. The history charts fill in by themselves within a few minutes.
- Paychecks marked received before 0.6.0 added no money to an account. To add it, undo the paycheck and mark it received again.
- Each metal you hold gets one Bought entry for today's amount.

## [0.5.4] - 2026-12-03

### What's new

- **Signed phone app.** The Android app is now signed with a permanent release key, and every release comes with it.

### Fixed

- **Phone app on every release.** 0.5.3 has no phone app attached because the build refused it. 0.5.4 is the first release with one.

### Upgrading

- On the phone, uninstall the app once, install 0.5.4 from the Release (or Obtainium) and sign in again. Earlier APKs used a different key. Your data is on the server, so nothing is lost.
- The server has no changes beyond 0.5.3.

## [0.5.3] - 2026-12-01

### What's new

- **Mark cleared.** A pending transaction has a Mark cleared button, on the web and the phone.
- **Time zone picker.** Time zone is a dropdown, and it is on the phone too.
- **Accounts grouped by type.** Current accounts, savings, credit cards, cash and investments are grouped, with a total on a group that holds several accounts.

### Fixed

- **Changing a transaction's date moves its envelope entry too.** Into another month it goes to that month's copy of the envelope, or the save is refused and says so. A new amount follows as well.

### Upgrading

- Upgrade the server before the phone. A phone on 0.5.3 needs the new time zone list, and against an older server it hides the Time zone row.
- An envelope entry left in the wrong month by an earlier date change stays there. Take it out of the envelope and file it again in the right month.
- The time zone picker no longer offers old alias names such as US/Eastern. A zone already saved keeps working.

## [0.5.2] - 2026-12-01

### What's new

- **Today is your day.** The server's day used to change at 7 p.m. in New York, and Net worth showed next month early. Budget Owl now uses your time zone, which you can change in Admin.
- **Paid bills fold into one line.** On the Budget page, bills with nothing left to pay this month collapse into one Paid line at the end of the list.
- **Metals under their metal.** The Assets page lists Gold, Silver, Platinum and Palladium, each with its total value.

### Fixed

- **Bills in the order they fall due.** The Budget page no longer sorts bills by name. A bill not due this month comes last.
- **A clearer debt plan chart.** Each payoff line is numbered to match the list under the chart, and debts paid off in the same month share one number.
- **Income with a pay range on the phone.** The range now wraps under the amount instead of squeezing the details into a narrow column.

### Upgrading

- Run deploy/upgrade.sh, then open Admin on the web once, on a computer set to your time zone. Check Time zone and change it if wrong. Until you open Admin, nothing changes.

## [0.5.1] - 2026-11-30

### What's new

- **What's new in each version.** Read what changed in every version on the web or the phone. Home says Updated to 0.5.1 once after an update. Any member can read it, and nothing leaves your server.
- **Your debt plan's extra counts in Committed this month.** It is listed as its own row, Debt plan extra, and What's left is lower by that amount, on the web and the phone.
- **The Bills page is now called Budget.** The web menu, the page title and the phone's tab say Budget. Nothing moves, and old bookmarks keep working.

### Fixed

- **A debt paid by a bill no longer looks as if its extra is missing.** The debt form shows Extra from your bill. Only add money you pay separately, as typing the bill's extra counted it twice.

### Upgrading

- What's left now subtracts your debt plan's monthly extra, so it and the weekly check-in's figure are lower by that amount. With no plan, or a plan that pays only minimums, nothing changes.
- Upgrade the server before installing the new phone app. The phone's What's new screen needs something an older server does not have.

## [0.5.0] - 2026-11-30

### What's new

- **Debts have a type.** Credit card, line of credit, car loan, student loan, mortgage, personal loan, medical or other loan. An older phone keeps a type it does not know when you edit the debt. (#37)
- **A debt paid by a bill follows that bill.** Fortnightly bills count 26 payments a year, extras like escrow are split out, and you can set up the debt from the bill. (#46, #45)
- **A clearer debt plan.** Debts are grouped by type, each says when money starts rolling onto it, and payoff months show on the Balance to zero chart. A debt can opt out of roll-over. (#48, #56)
- **Interest saved, and the schedule.** The plan and each debt show interest saved, how much sooner, and a month-by-month schedule. A debt with no rate asks for one. All estimates. (#50)
- **Credit cards have a page of their own.** See what the card owes, unpaid purchases and payments, pay from an account, log interest and fees, and add the card to the debt plan.
- **Bills know more.** A bill can start on a date, say which account it is paid from, and keep a Where to pay web address. Mark paid uses the account. (#47, #52, #49)
- **What's left is your income less Committed this month.** Committed has four parts, Bills, Envelopes, Debt payments and Goals, and each opens to what is in it. (#53)
- **Envelopes can repeat every month.** Change the amount for this month only or from this month on, and stop repeating from a month you choose. Earlier months never change. (#51)
- **Set money aside for a goal from an account.** The transfer is recorded in both accounts and can count toward a goal. (#24)
- **The Android app comes from GitHub Releases, and Obtainium keeps it up to date.** Each release has its signed phone app and checksum. (#38)
- **Assets and net worth.** Record a home, a car, metals or anything else you own, and see your net worth by month on the web and the phone. (#36)
- **Live metal prices, off unless you turn them on.** An administrator can switch them on in Admin. Only a metal's symbol is sent, never anything about you. (#36)

### Fixed

- **Safer Where to pay addresses.** An http address with a leading zero or a single number, such as 010.8.8.8, is no longer accepted. Use https.
- **Phone date filters.** A bill's First payment and the From and To filters open their calendars on today's date.

### Upgrading

- Upgrade the server before installing the new phone app. An older phone keeps working.
- On each Android phone, once: sign out, uninstall Budget Owl and install it again with Obtainium. Earlier APKs used another key. Nothing on the server changes. (#38)
- Your figures stay the same. Existing cards become Credit card and other debts Other loan. A bill linked to a debt moves from Bills to Debt payments.
- A debt whose bill pays more than its minimum counts only the minimum until you answer the question on its page.
- Live metal prices are off until you turn them on in Admin. To use another price source, set BUDGETOWL_METAL_PRICES_BASE_URL (HTTPS only). (#36)
- Existing envelopes stay in their own month. This month, Envelopes offers to repeat last month's. (#51)

## [0.4.0] - 2026-11-29

### What's new

- **Home.** The app opens on one page showing how the month is going: What's left, bills coming up, lowest envelopes, accounts, goals and debt. On the phone, Check-in moves to More. (#40)
- **Owners can see and sign out every member's devices**, on the web and the phone. Members and viewers see only their own. (#42)

### Fixed

- **Paychecks due on the same day keep their order** in the weekly check-in.
- **The check-in separates what needs you from what is only to know.** A paycheck not yet received offers Mark received right there, and the phone's check-in cards no longer touch. (#41)
- **Moving money into a credit card, or into an account linked to a debt, says it is a card payment.** It has no category. (#43)
- **Signing out a phone that is already signed out** no longer pretends to succeed.

### Upgrading

- Upgrade the server before installing the 0.4.0 phone app. Its Household devices and paycheck lines need a 0.4.0 server. A phone a release behind keeps working.
- After upgrading, the web app opens on Home instead of Transactions. Bookmarks still work. An upgraded phone opens on Home, with Check-in at the top of More.
- The check-in's first step now appears in any week with a paycheck not yet marked received. Before, a matching deposit was enough to hide it.
- Each sign-out by an owner is written to the server log.

## [0.3.0] - 2026-11-29

### What's new

- **Pay once, record it everywhere.** Envelope spending or a paid bill can say which account paid it, and one save records it there too. Undoing removes only what it recorded. (#23, #30)
- **Put a transaction in an envelope** from its row, or choose one when you record it. Each transaction shows what it pays for, and each envelope entry and paid bill shows its account.
- **Each account choice remembers the one you used last**, for you, on this device.
- **The debt plan asks for your extra, not a total.** Enter what you put towards debt on top of your minimums. Balance to zero adds a Minimums only line to compare. (#35, #28)
- **On the phone, select a bill's, income source's or envelope's name for its actions.** (#34)

### Upgrading

- Upgrade the server before installing the new phone build. Against an older server, the new Paid with, Paid from and Envelope choices are refused. Leaving them unset still works.
- Nothing you recorded changes. Existing links stay, and undoing one never deletes a transaction that was already there.
- On a phone that has not updated yet, Mark due, Skip, Forget and deleting an envelope entry also delete the transaction they recorded. Update the app before undoing such a payment.
- Your debt plan total at or above today's minimums becomes the extra above them, so every date stays. A total below them is kept whole as the extra.

## [0.2.0] - 2026-11-28

### What's new

- **Income keeps its history.** A raise or pay cut applies from the date you choose, so earlier months keep the pay you really had. Retiring an income source asks for its last day. (#21)
- **Pay that varies.** An income source can be hourly, with your take-home rate and the fewest and most hours a week. Plans use the low end. (#20)
- **Each paycheck has its own row.** Mark a paycheck received when it lands, with the deposit if you have one, or undo it.
- **Admin shows the version** your server runs, and the phone shows its own under More, About. (#32)
- **The owl.** Budget Owl has its own icon on your phone's home screen and in your browser tab.

### Fixed

- Pressing Escape on the category, envelope or log-spend dialog no longer stops it opening again. (#14)
- Transactions and envelope meters are readable in the dark theme. (#15)
- A phone screen no longer stays on loading when the app cannot save what it fetched. (#16)
- Dates are right where you are: I paid it records your day, and a bill due on the 1st says the 1st. (#17, #25)
- The debt plan's table of debts is readable, and an unranked debt shows when it would be paid off. (#26)
- Edit forms show amounts as you entered them, and a refused pay change says what to do. (#27)

### Upgrading

- Run deploy/upgrade.sh as usual. It backs up first. Every income source you already have keeps its amount, as fixed pay with no start date.
- Upgrade the server before you install the new phone app. The older phone app keeps working with the new server.
- The new phone app installs over the old one.
- This upgrade runs the previous deploy/upgrade.sh, so it does not print these notes and Admin shows 0.2.0 without a commit. Upgrades from here on do both.
