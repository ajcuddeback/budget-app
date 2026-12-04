# Changelog

What changed in each version of Budget Owl, newest first, for the person who runs it. The format
follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/); version numbers follow
[Semantic Versioning](https://semver.org/). `deploy/upgrade.sh` prints the sections that are new
to you after an upgrade.

Admin → This instance shows the version your server runs. A number such as `0.2.0+1a2b3c4` means
a build from between two releases: version 0.2.0 plus the changes made since, up to commit
`1a2b3c4`.

## [Unreleased]

- **Developer rule: money that moves, moves an account.** CLAUDE.md now requires every action that says money moved to record the matching transaction and to test the account balance (#87, #88, #89).
- **Taking money out of a goal puts it in an account (server).** A withdrawal from a goal can name the account the money went **Into**: it records a transfer out of the account the goal is kept in, or, for a goal kept in no account, a money-in transaction, in the same save, so the account's balance moves; naming the goal's own account records nothing more. Removing the withdrawal removes what it recorded and never a transaction you only linked. The weekly check-in's surplus to a goal can name an account to take it **From**, recorded the way a contribution's *From* is. Leaving the account out records the withdrawal alone, as before, and a later import offers a recorded deposit as *Same one*. Existing contributions are not changed. Upgrade the server before the phone. (#89)
- **A debt payment from an account takes the money out of it (server).** *Paid from* on a manual debt payment, *Pay extra* and the weekly check-in's surplus to a debt can now record the payment as money leaving that account, in the same save, so the account's balance moves; a debt paid by a bill files it under that bill's category. Deleting the payment removes a transaction it recorded and never one you only linked; editing the amount or date follows it unless it is reconciled or matched to a statement. Leaving the option off (or an older phone) records the payment alone, as before, and a later import offers the recorded payment as *Same one* so nothing is counted twice. Payments logged before this release are not changed. Migration V56 is additive; the check-in's surplus answer gains an optional account. Upgrade the server before the phone. (#88)
- **A debt payment from an account takes the money out of it (web).** Logging a payment and *Pay extra* show *Take it out of {account}*, ticked, once a *Paid from* account is chosen, and the payment history says *Taken out of {account}*. Untick it to record the payment alone, as before. The weekly check-in's surplus to a debt or a goal has an optional *From* account, preselected when you have exactly one open account in the right currency. Needs the server upgraded first.
- **Taking money out of a goal puts it in an account (web).** The withdrawal dialog has an *Into* account, set to the goal's own account when it has one, and the history shows *Into {account}*. Needs the server upgraded first.
- **A debt payment from an account takes the money out of it (phone).** The same on iOS and Android: *Log a payment* and *Pay extra* show a *Take it out of {account}* box, ticked by default once *Paid from* names an account, and the history says *Taken out of {account}* for a payment that recorded its transaction. Unticked, or with no account, the phone sends what it always did. The weekly check-in's surplus to a debt or a goal gains an optional *From* account, preselected when only one account fits and hidden for a goal kept in no account. The new refusals have their own messages. Needs the server upgraded first. (phone, #88)
- **Taking money out of a goal puts it in an account (phone).** The same on iOS and Android: *Take money out* has an *Into* picker, opening on the account the goal is kept in (or none, for a goal kept in no account) and optional, and the history says *Into {account}*. Set-aside is unchanged. Needs the server upgraded first. (phone, #89)
- **Metals value history (server).** The server now keeps every spot price it fetches (kept in full for a year, then reduced to each day's last price, which is kept for good) and can answer what your metals were worth over time, one series per metal, from what you actually held on each date: `GET /api/assets/metals/history?range=1w|1m|3m|1y|all`, as every reading for a week or a month, daily for 3 months and a year, weekly (monthly past two years) for all. A metal holding gains dated **Bought** and **Sold** entries (`GET`/`POST`/`DELETE /api/assets/{id}/metal-entries`, a date and a quantity, no price); its quantity is their sum and never goes below zero on any date (`400 metal-quantity-negative`), and the holding's own quantity stays as the current total, so older phones keep working. An older phone that edits the quantity has the difference recorded as a Bought or Sold today. Each existing metal holding gets one Bought entry of its current quantity, dated the day it was added; earlier history comes from the stored daily prices, with no intraday detail before this upgrade, and with live prices off the history uses those daily prices and says so. Migration V53 is additive (one check is relaxed so a sold-out holding can sit at zero) and changes nothing you see on upgrade. Upgrade the server before the phone. On the web, the Assets page gains a **Metals over time** chart (one line per metal, 1 week to All, with each metal's value now and its change over the range, and a note when live prices are off) and each metal holding gains a **Bought and sold** page to list, add and delete entries.  On the phone, the Assets screen gains the same **Metals over time** card (one small chart per metal on its own scale, the range switch, the table) and each metal holding gains a **Bought and sold** screen to list, add and delete entries; a phone build that has them needs a server that has the routes, and hides the card on one that does not. (#80)
- **Marking a paycheck received puts the money in its account (server).** *Received* can now record the deposit: a money-in transaction in the income source's account, dated the pay date, in the same save, so the account's balance moves. Re-marking with a new amount updates it; *Undo* removes a deposit it recorded and never one you only linked. Leaving the option off records the paycheck alone, as before, for people who import statements; a later import offers the recorded deposit as *Same one* so nothing is counted twice. Receipts marked before this release are not changed (undo and re-mark to record one). Migration V54 is additive; an older phone behaves as before. Upgrade the server before the phone. The web *Received* dialog (and the weekly check-in's *Mark received*) now has an *Add to {account}* box, ticked by default when the source has an account, and a received row says *In {account}* when its deposit was recorded. (web, #87)
- **Marking a paycheck received puts the money in its account (phone).** The same on iOS and Android: *Received* on Bills & income, and *Mark received* in the weekly check-in, show an *Add to {account}* box ticked by default when the income source has an account (the check-in reads the source's own account, not the matched one), send your choice as `recordDeposit`, and leave it out when there is no account, when the paycheck's deposit is linked rather than recorded, or when the server is older. A received row says *In {account}* when its deposit was recorded, and the new refusals have their own messages. Every new field is optional, so a phone on an older server behaves as before; needs the server upgraded first for the box to do anything. (phone, #87)
- **Planner (server).** Try changes to your plan without touching your real budget. A scenario is shared with your household and follows your real plan: it stores only the changes you make to it (a new bill, a raise from a month, an income source ending, an envelope, a bigger debt-plan extra), so an untouched one always equals what you have. Pick a month, this month or up to 24 ahead, and see What's left, committed and income for real and for the scenario side by side, with the bills, income and envelopes that changed marked, and a note that a future month counts your debts as they are today. One change at a time can be applied to your real plan, confirmed against the version you saw. Up to 10 scenarios and 100 changes each; a viewer can read but not change them. New endpoints under `/api/scenarios`. On the web, Planner is in the menu after Budget: list, make, rename, duplicate and delete scenarios, pick a month, add, change or remove a bill, income source, envelope or the debt-plan extra, and apply one change at a time after a confirmation that shows the real value beside the new one; a viewer sees it all and changes nothing. On the phone, Planner is under More: the same list (new, rename, duplicate, delete, stopping at 10), and a scenario with **Changes** and **Month** segments. Month opens on next month and shows income, committed and What's left as real, scenario and the difference stacked for a narrow screen, then the month's items marked Added, Changed, Removed or Needs a look. The same add, change and remove sheets, apply with a confirmation showing the real value beside the new one, and a clear message for a changed (409), gone (422) or already applied (404) change and for a rate limit (429). Changes need a connection and are never queued; the last month read stays on screen, labelled with its age. A viewer sees it all and changes nothing. The phone build that shows Planner needs this server. Upgrading adds two empty tables and changes no figure. (#54)
- **"Same one?" and card payments in an import (server).** A statement row that looks like something you already recorded can now be answered *Same one* (your row takes the bank's identity, `CLEARED`, its date unless the row is a transfer, a paid card item or in an envelope, and its payee only if it had none), *New one* or *Skip*; an unanswered row is skipped, as before. A payment to a card in a bank statement is recognised by a saved rule, the card's last four digits or a card-payment phrase with an issuer name, and you choose the card (or split it across two to five, or say it is not a card payment): it is then written exactly as Pay a card writes it (items paid, the debt plan and the bill follow), or paired with the card's own row if you imported that first. The card's own statement offers *same payment?* for a payment another account recorded. A chosen card is remembered as a rule that only pre-selects; `GET`/`DELETE /api/accounts/{id}/import-card-rules` list and forget them. Undoing the import takes all of it back. Migration V52 is additive and changes nothing on upgrade; an older phone's commit behaves as before. Upgrade the server before the phone. (#57, #65)
- **"Same one?" and card payments in an import (web).** The import review asks Same one / New one / Skip for a likely match, and which card (or a split that must add up exactly, or not a card payment) for each card payment; the result shows rows matched and card payments recorded; a blocked undo says why; a card's page lists its import rules with Remove. (#57, #65)
- **"Same one?" and card payments in an import (phone).** The same on iOS and Android: Same one / New one / Skip for a likely match (Skip chosen, Same one hidden when the server will not take it), the card question with the suggestion pre-selected, a split across two to five cards that must add up exactly, *Not a card payment* and *same payment?*, the commit waiting on any unanswered bank-side question, the result counts, the blocked-undo sentence, and an Import rules list with Remove on a card's page (hidden for a viewer, and left out if the server is older). Every new field is optional, so a phone on an older server behaves as before; needs the server upgraded first for the questions to appear. (#57, #65)
- **Pay a card.** The server can pay one to five cards from one account in a single request (`POST /api/card-payments`), a lump sum that is one transfer per card tied together so one bank payment can later be matched to it. Paying a card, here or with *Pay from*, also logs the payment on a manually tracked debt linked to the card (with its interest split, and it can only be changed by undoing the card payment) and marks the bill that pays the card's debt paid for that month, as an auto match you can see and that never overwrites a status you set. Undoing the card payment takes both back. A card in the debt plan may now link a bill. The card's page adds what you paid this and last month, its minimum and its next due date, and the weekly check-in's Bills step asks *Did you pay Amex?* for a card that is due and unpaid. Nothing changes on upgrade until you pay a card. Upgrade the server before the phone. (#66)
- **Planned extra payments.** Plan a one-off extra for a month, such as December's third paycheck, for one debt or for *Let the plan decide* (the debt your strategy would pay next, shown as "Visa now"). It sits on top of your minimums and the regular extra for that month only: the plan's chart dips there, payoff dates, interest saved and *Balance to zero* follow it, and money beyond a debt's balance rolls on to the next debt. On Bills & income the month's planned extras are their own rows under Debt payments and come off What's left; other months are unchanged. A payment you log can say how much of it fulfils a planned extra, so a plan and a payment are never counted twice, and deleting the payment gives its part back. *Pay extra* on a debt is the same log-a-payment form. Past months can't be planned, an archived debt's planned extras are kept but don't count, and deleting a debt deletes them. Nothing changes on upgrade until you add one. Upgrade the server before the phone: the phone lists, adds, edits and deletes planned extras, offers *Pay extra* on a debt and on each plan row, and adds them to the Budget page, the plan's *Upcoming planned extras* and the schedule. (#68)
- **A bill's amount and a debt's terms change from a date.** Raising your mortgage escrow, a rate change or a refinance no longer rewrites the months before it: Bills & income, the payoff plan, the rebuilt net worth and debt plan histories all use the amount or terms that were true in each month. You choose *From when?* when you change a bill's amount (a date) or a debt's rate, minimum, payment, term, escrow, insurance, fees or extra (a month); the web and the phone both show a **Changes over time** history and let you remove a change. A change made without saying when applies from today, so an older phone never touches the past. Upgrade the server first: it keeps every existing figure as it was and writes one starting row for each bill and debt, and it rebuilds the net worth and debt plan histories once, which proves nothing moved. (#61)
- **Debt plan: what actually happened.** *Balance to zero*, on the web and the phone, now draws your Actual total debt since the plan started, a labelled Today line the projections carry on from, and markers where a debt was paid off or the plan changed, with a 1 year | All switch and a *Paid each month* table. A debt's Payments tab has *Kept balances* and *Add an old statement*, which stretches the history back without changing today's balance or the plan, and can be removed. Behind it: `GET /api/debt-plan/history`, `POST/DELETE /api/debts/{id}/past-balances`, `GET /api/debts/{id}/balances`, migration V48. The history fills itself in after upgrading (the same background run as net worth); nothing the previous release reads changes. Upgrade the server first: an older server leaves the chart as it was. (#73)
- **Net worth over time.** The Net worth page shows a line of your net worth by day (3 months, 1 year or All), and Home's net worth card a small one-year line. Past days are rebuilt from your data, so importing old statements or backdating a transaction corrects the line within minutes. On first start after upgrading, history fills in by itself back to the day every account, debt and asset you hold had a known value; the page says which item sets that day. Upgrade the server before the phone: an older server simply hides the chart. Transactions dated before 1900 or after 9999 are now refused; existing ones are untouched. (#69)
- A debt's page is now tabs: **Overview**, **Payments**, **Schedule** and **Terms**, under a header that always shows what you owe and when it's gone. The same on the web and the phone; the tab you pick is kept as you step between debts. Nothing to do on upgrade. (#59)
- Releases are cut by CI: when the owner merges a version bump, the tag, the GitHub Release with its notes and the signed phone app appear, after you approve the build in Actions. Nothing to do on upgrade.
- Much less text on the screens. Hints are one short line, and the explanations of how a figure is worked out sit behind a small ⓘ button ("How is this worked out?") on the web and the phone. "Solved" now reads "Estimated". (#60)

## [0.5.4] - 2026-12-03

### What's new

- Releases are cut by CI: when the owner merges a version bump, the tag, the GitHub Release with its notes and the signed phone app appear, after the owner approves the build in Actions.
- The phone app is signed with the owner's release key. Its certificate fingerprint is in the Android release signing guide.

### Fixed

- The release build read the APK's signer with the older Android build tools' wording only. With build-tools 37 it found no signer and refused the APK, so 0.5.3 has no phone app attached. 0.5.4 is the first release with one.

### Upgrading

- On the phone, uninstall the app once and install 0.5.4 from the Release (or through Obtainium), then sign in again. Earlier APKs were signed with a different key, so this one can't install over them. Your data is on the server, so nothing is lost.
- The server has no changes beyond 0.5.3.

## [0.5.3] - 2026-12-01

### What's new

- A pending transaction has a **Mark cleared** button on the web and the phone. Nothing to do on upgrade; the server accepts it with the existing update call.
- Time zone is a dropdown, and it's on the phone too.
- Accounts are grouped by type — current accounts, savings, credit cards, cash, investments — on the web and the phone, with a total on a group that holds several accounts.

### Fixed

- Changing the date of a transaction that is in an envelope now moves its envelope entry too. Into another month, it moves to that month's copy of the same envelope; if that month has none, the save is refused and says so. An entry you dated yourself keeps its date, and one you filed in a neighbouring month on purpose stays there. Changing the amount follows as well. Nothing is rewritten on upgrade: entries a past date change left behind stay as they are, and the upgrade only counts them in the server log.

### Upgrading

- Upgrade the server before the phone. A phone on 0.5.3 needs the new time zone list, and against an older server it hides the Time zone row.
- An envelope entry left in the wrong month by an earlier date change stays where it is. Take it out of the envelope and file it again in the right month.
- The time zone picker no longer offers old alias names such as `US/Eastern`. A zone already saved keeps working.

## [0.5.2] - 2026-12-01

### What's new

- **Today is your day, not Greenwich's.** The server's day used to change at 7 p.m. in New York,
  and Net worth showed next month early. The first time you open Admin, Budget Owl takes your
  browser's time zone; change it any time under **Time zone** in Admin. Until you open Admin,
  nothing changes.
- **Paid bills fold into one line on the Budget page.** Bills with nothing left to pay this month
  collapse into "Paid (3) · $1,844.30" at the end of the list; tap it to see them.
- **Precious metals are listed under their metal on the Assets page**, Gold, Silver, Platinum
  and Palladium, each with its total value.

### Fixed

- **The Budget page lists bills in the order they fall due**, not by name. A bill not due this
  month comes last.
- **The debt plan's chart no longer piles debt names on top of each other.** Each payoff line is
  numbered to match the list under the chart, and debts paid off in the same month share one
  number label.
- **Income with a pay range no longer squeezes its details into a narrow column on the phone.**
  The "Each time" range now wraps under the amount instead.

### Upgrading

- Run `deploy/upgrade.sh`, then open **Admin** on the web once, on a computer set to your time
  zone. Budget Owl takes that zone; check it under **Time zone** and change it if it is wrong.

## [0.5.1] - 2026-11-30

### What's new

- **What's new in each version, on the web and the phone.** Open **What's new** in the web menu,
  or **More → What's new** on the phone, to read what changed in every version, newest first. Home
  says **Updated to 0.5.1** once after an update, with a link there; dismiss it and it stays away
  until the next update. Any member can read it, a viewer included, and nothing leaves your server.

- **Your debt plan's extra now counts in Committed this month.** If your plan puts $1,000 a month
  towards debt beyond the minimums, **Debt payments** lists it as its own row, **Debt plan extra**,
  and **What's left** is lower by that amount, on the web and on the phone. The warning that the extra
  was more than what is left is gone: a month that cannot pay it simply reads as short.

- **The Bills page is now called Budget.** It is where income, bills, envelopes, debt payments, goals
  and Committed this month come together, so the web menu, the page title and the phone's tab now say
  **Budget**. Nothing moves: `/bills` still opens it on the web, and old bookmarks keep working.

### Fixed

- **A debt paid by a bill no longer looks as if its extra is missing.** On a monthly bill whose split
  you have confirmed, the debt form shows **Extra from your bill** (for example $160.41 a month),
  read-only, above the field now named **Extra you pay on top of the bill**, and the debt's page
  reads _"Extra each month: $160.41 from the bill + $0.00 on your own."_ Only add money you pay
  separately; typing the bill's extra there counted it twice. No figure changes.

### Upgrading

- **What's left now subtracts your debt plan's monthly extra.** After upgrading, What's left and the
  weekly check-in's figure are lower by exactly that extra; a household with no plan, or a plan that
  pays only the minimums, sees no change. Nothing else moves, and a phone one release behind still
  works.
- Upgrade the server before installing the new phone app: the phone's What's new screen reads a
  route the older server does not have.

## [0.5.0] - 2026-11-30

### What's new

- **Debts have a type**: credit card, line of credit / overdraft, car loan, student loan,
  mortgage, personal loan, medical or other loan, on the web and on the phone. Pick it when you add a debt or edit its terms, and it
  shows on the debt's row. After upgrading, your cards read **Credit card** and your other debts
  **Other loan** until you change them; nothing else about them changes. (#37)
- **The phone keeps a debt type it does not know.** Editing such a debt on an older phone no
  longer turns it into **Other loan**; the type is sent only when you choose a new one. (#37)
- **A debt paid by a bill follows that bill.** A fortnightly bill pays 26 times a year, so two
  months a year have three payments. A mortgage's escrow, mortgage insurance and fees can be
  named for each payment, and the page shows the split: _"$2,100.00 payment: $1,500.00 to the
  loan ($153.32 extra)"_. A debt can also carry a regular extra of its own each month. Until you
  say what a bill above the minimum pays, only the minimum counts: the debt's page asks _"Your
  $2,100.00 bill is $753.32 more than the $1,346.68 minimum. What is the rest?"_ (#46)
- **Debts grouped by type.** The debt plan shows when each kind of debt is gone, soonest first,
  with what is owed on it. Grouping changes no order and no payment. (#48)
- **Interest saved, and the schedule.** The plan and each debt show the interest saved against
  each debt paid at its own minimum, with the subtraction written out and how many months
  sooner, and two before-and-after charts. Each debt's page has its month-by-month schedule,
  one year at a time. A mortgage can record its original amount and term; the page says when the
  minimum differs from what the formula gives, and still uses your minimum. All of it is an
  estimate, and says so. (#50)
- **Roll-over in words.** Each debt in the plan says when money starts rolling onto it and how
  much. The comparison line is now named **No extra (freed minimums still roll)**. A debt's page
  shows both dates: on its own payment and in your plan. A debt can be marked **Don't roll money
  onto this debt**, and the plan says when snowball gives the same date. (#56)
- **Payoff markers on Balance to zero**: each debt's payoff month is marked on the chart and
  listed under it.
- **Interest saved needs a rate.** A debt with no interest rate now says _Add the interest rate to
  see interest saved_ instead of showing $0, and the totals for its type and the plan leave it out
  and say so (_excludes 1 debt with no rate_). On a debt's page, _each debt at its own minimum_ now
  starts from the debt's next payment, as _Gone by_ does, so a debt paying only its minimum shows
  the same month for both.
- **Credit cards have a page of their own**, on the web and on the phone: what the card owes, how
  much of your limit that is, each purchase not yet paid with how long it has waited, and recent
  payments. **Pay from…** records one transfer from the account you choose and ticks off the
  oldest purchases it covers; you can change the ticks, or **Pay the whole balance**. **Undo**
  returns the purchases to unpaid. **Log interest** and **Log annual fee** record them on the card
  under _Interest & fees_. A card can now have a credit limit, statement day, due day and APR, and
  **Add to debt plan** puts it in the plan owing what the card owes. See
  [Pay a credit card](userguide/features/pay-a-credit-card.md).
- **A bill can start on a date**, on the web and on the phone: nothing is due before **Starts on**,
  so a bill that starts next month adds nothing to this month's bills, what's left, the check-in
  or Home. An every-other-week bill's date is now its **First payment**, and it is never due before
  it. (#47)
- **A bill says which account or card it's paid from**, on the web and on the phone. **Mark paid**
  uses it, and you can pick another for one payment; a payment keeps the account it really used.
  **Show bills paid from** lists one account's bills and what they come to this month, and a
  card's page lists the bills paid with it. A bill paid on a card becomes an unpaid purchase on
  the card. If the account is archived, the bill still names it and Mark paid asks for another.
  (#52)
- **Set up the debt a bill pays off from the bill itself**, on the web and on the phone: tick
  **This bill pays off a debt**, then **Create the debt now** (its name and minimum come from the
  bill; you add the type, balance and rate) or **Link a debt you already have**. The bill and the
  debt are saved together, so the amount is entered once. (#45)
- **Save where you pay a bill or a debt**, on the web and on the phone: **Where to pay** takes the
  web address, and the bill, Home's Coming up, the check-in and the debt's page say **Pay at** and
  the site. It opens in a new tab, or the phone's own browser. Only `https://` addresses are
  accepted, or `http://` to a computer on your own network; Budget Owl never visits them. (#49)
- **What's left is your income less one figure: Committed this month**, on Bills & income and
  Home, on the web and on the phone. Committed has four parts — Bills, Envelopes, Debt payments
  and Goals — and each opens to what's in it. A bill that pays off a debt is listed under Debt
  payments with its debt, beside every other debt's minimum. A part at $0.00 with goals, envelopes,
  bills or debts behind it says why — nothing planned this month, another currency, or archived —
  and links to where to change it. (#53)
- **Envelopes can repeat every month**, on the web and on the phone. **Add envelope to this
  month**, on Envelopes and Home, asks for the amount, then the name and category, with
  **Repeats every month** ticked. Each month gets its own copy as soon as you look at it, months
  ahead included. Change the amount for **This month only** or **This month and later**, and
  **Stop repeating** from a month you choose; earlier months never change. Envelopes has a
  **This month** button, and on Bills & income an Envelopes line at $0.00 says why and links to
  the month. Up to 100 envelopes can repeat at once; one stopped from a later month counts until
  that month. (#51)
- **Set money aside for a goal From an account**, and **a transfer can count toward a goal**, on
  the web and on the phone. Choosing another account records the transfer into the goal's account
  too, so it is entered once; removing either removes both. A transfer's goal is marked on the row
  the money arrived in. What's left still counts each goal once: its plan, or what was set aside
  if that is more. A transfer counts toward one goal only: linking its other half to a second
  goal, or pairing two rows that each count toward a goal, is refused. (#24)

- **The Android app now comes from GitHub Releases, and Obtainium keeps it up to date.** Each
  release attaches `budget-owl-<version>.apk`, signed with the project's own release key, and its
  SHA-256 checksum. Install Obtainium and add `https://github.com/ajcuddeback/budget-app`; the
  phone page of the user guide has the steps. A build of your own still works, and says it is
  signed with your computer's key. (#38)
- **Assets and net worth.** Record what you own that isn't in an account: a home, a car, gold,
  silver, platinum, palladium or anything else, each at a value and the date it is from. Link a
  home or car to the loan it secures and both pages show your equity. A metal holding is its
  weight, in troy ounces or grams, and its purity. The new **Net worth** page adds assets and
  your open accounts and takes off your debts, counting each thing once, and shows what your
  assets were worth at each month's end; Home gains a small Net worth card once you have an asset.
  On the web and on the phone. See [Track what you own](userguide/features/track-what-you-own.md)
  and [See your net worth](userguide/features/see-your-net-worth.md). (#36)
- **Live metal prices, off unless you turn them on.** An administrator can switch them on in
  Admin → This instance, which says exactly what is sent: your server asks
  `api.gold-api.com` for the spot price of each metal, one request per metal carrying only its
  symbol, at most every four hours. Nothing about your holdings, accounts or household is sent.
  See [Turn on live metal prices](userguide/features/turn-on-live-metal-prices.md). (#36)

### Fixed

- The sample data behind the phone's card and import screens, and behind the web's debt payment
  history, no longer depends on the day it was recorded. Recording it again gives the same result
  on any day, so the checks no longer fail the day after a recording.
- A **Where to pay** address starting `http://` is no longer accepted for an IP address written
  with a leading zero or as a single number, such as `http://010.8.8.8`. A browser reads those as
  a different, public address. Use `https://`, or write the address the usual way, such as
  `http://10.0.0.5`.
- On the phone, a bill's **First payment** date and the transactions list's **From** and **To**
  filters open their calendars on the app's today, as every other date field does.

### Upgrading

- Upgrade the server before installing the new phone app: a new phone sends a debt's type, which
  an older server refuses. Existing cards become **Credit card** and other debts **Other loan**;
  every other figure is unchanged.
- No debt's date moves on upgrade because of a bill. A debt whose bill is more than its minimum
  keeps counting only the minimum until you answer the question on its page. A debt paid by a
  fortnightly or weekly bill is now dated by that bill's payment days, so its month can move
  by one either way for the same yearly total.
- New phone builds read the new plan figures only from an upgraded server; an older phone keeps
  working against the new server.
- After upgrading, a debt whose payment day has passed this month can read its _each at its own
  minimum_ date a month later than before, now matching its _Gone by_. An older phone shows a debt
  with no rate as _this plan does not clear every debt_ rather than asking for the rate.
- Purchases on a card recorded before this version are not listed as unpaid; the card's balance is
  unchanged and paying the whole balance still pays them. Debts already linked to a card keep their
  own balance. Update the server before the phone.
- Existing bills have no start date and fall on the same dates as before, except an
  every-other-week bill counted from a date still in the future: it now starts on that date, so
  the weeks before it stop showing it as due. A payment you recorded before it is kept and counted,
  and says so.
- No existing bill has a **Paid from** account until you choose one, so Mark paid works as before.
- No bill or debt has a **Where to pay** address until you add one. Upgrade the server before the
  phone: an older server refuses a save from a new phone that includes an address.
- **What's left is unchanged to the cent** after upgrading; it is only grouped differently. A bill
  linked to a debt moves from Bills to Debt payments, so Bills goes down by what Debt payments
  goes up. An older phone keeps showing the five figures it showed before.
- **Once, on each Android phone, sign out, uninstall Budget Owl and install it again
  with Obtainium.** Every earlier APK was signed with the key of the computer that built it, so the
  signed release cannot install over it. Uninstalling erases only the app's copy on the phone;
  nothing on the server changes, and signing out first ends that phone's old sign-in (otherwise
  sign it out from Devices on the web). From then on each release updates the last. As before,
  upgrade the server before accepting a phone update. (#38)
- Assets add three tables and one setting. After upgrading you have no assets, net worth equals
  your open accounts less your debts, and live metal prices are **off**: your server makes no new
  outbound request until an administrator turns them on. To point it at a different price source
  of the same shape, set `BUDGETOWL_METAL_PRICES_BASE_URL` (HTTPS only). Upgrade the server before
  installing the new phone app; an older phone simply has no Assets screen. (#36)
- Every envelope you already have stays in its own month and does not repeat, so **What's left
  is unchanged** after upgrading. On this month, Envelopes offers **Repeat this every month?** for
  last month's envelopes that have no copy yet. Goal contributions and transfers already recorded
  stay as they are; none is linked to the other. Upgrade the server before the phone: a new phone
  can send **Repeats every month**, **From** and **Counts toward a goal**, which an older server
  refuses. An older phone keeps working, and sees repeating copies as ordinary
  envelopes. (#51, #24)

## [0.4.0] - 2026-11-29

### What's new

- **Home**, on the web: the app now opens on one page showing how the month is going. What's
  left, bills coming up in the next two weeks, the envelopes running lowest, your accounts, goals
  and debt, each opening its own page. The weekly check-in card moves here from the top of
  Transactions. Home only reads; nothing on it changes your budget. (#40)
- **Home on the phone.** The app now opens on Home: this month's What's left, bills coming up in
  the next two weeks, the envelopes running lowest, your accounts, goals and debt plan, each one
  tap from its own screen, with the weekly check-in's prompt at the top. Check-in moved from the
  tab bar to the top of More. Home only reads; nothing on it changes your budget. (#40)
- **Owners can see and sign out every member's devices**, on the web and on the phone. Devices now
  has a **Household devices** section for an owner: each member by name with the browsers and
  phones they are signed in on, each with **Sign out**. Members and viewers see only their own, as
  before. Each sign-out by an owner is written to the server log. (#42)

### Fixed

- **Paychecks due on the same day keep their order in the weekly check-in.** They now read by
  income name, so the check-in shows them the same way every time you open it.
- **The check-in's What's new separates what needs you from what is only to know**, on the web
  and on the phone. The heading counts only the questions, under **Needs you**; the paychecks are
  listed under **For your information**. A paycheck you marked received on Bills & Income says
  so, and one not received yet offers **Mark received** right there, instead of "Paycheck not
  seen yet … Nothing to do". (#41)
- The phone's check-in cards no longer touch each other. (#41)
- **Moving money into a credit card, or into an account linked to a debt, says it is a card
  payment**: the purchases were counted as spending when you made them, and the payment just
  settles them, so it has no category. (#43)
- Signing out a phone that is already signed out, or whose sign-in has expired, now answers "not
  found" instead of pretending to succeed, and no longer writes a sign-out to the server log. The
  server log line for a phone's sign-out no longer includes the device's id.

### Upgrading

- Upgrade the server before installing the 0.4.0 phone app: the new app's Household devices and
  paycheck lines read what only a 0.4.0 server sends.
- Home needs no migration and no API change. After upgrading, the web app lands on Home instead of
  Transactions; bookmarks to `/transactions` and every other page still work. An upgraded phone
  opens on Home and finds Check-in at the top of More; a phone a release behind is unchanged.
- No migration for devices: two new owner-only endpoints. A phone a release behind keeps working
  and simply does not show Household devices.
- No migration for the check-in: its paycheck lines gain two optional fields, `received` and
  `receivedAmount`. A phone a release behind ignores them. What changes: the check-in's first step
  now appears in any week with a paycheck not yet marked received, where before a matching deposit
  was enough to hide it.

## [0.3.0] - 2026-11-29

### What's new

- **Pay once, record it everywhere**, on the web and on the phone. Logging spending in an envelope
  can say which account it was **Paid with**, and marking a bill paid can say which account it was
  **Paid from**: one save then records the payment in that account too. Leave it as "Not from an
  account" and nothing changes.
  Deleting or undoing the entry or payment removes the transaction it recorded, and never one that
  was already there. (#23, #30)
- **Put a transaction in an envelope** from its row, or choose an **Envelope** when you record one.
  Each transaction shows what it pays for — "Envelope: Groceries", "Bill: Rent" — and each
  envelope entry and paid bill shows "Paid from Everyday Checking", which opens the transaction.
- Each account choice remembers the one you used last, for you, on this device. On the phone it
  is forgotten when you sign out.
- **The debt plan asks for your extra, not a total.** Enter what you put towards debt on top of
  your minimums; minimums are always paid, so there is no "less than the minimums" any more. On
  upgrade a total at or above today's minimums becomes the extra above them, so every date stays
  where it was; a total below them is kept whole as the extra. When you pay a debt off after
  setting your plan, its minimum stays in the plan and rolls down, so no other date slips: _"Extra $260 · plus $185 freed
  from Visa"_. Archiving or deleting a debt takes its minimum out. **Balance to zero** adds
  a dotted **Minimums only** line and says how much sooner and cheaper your extra makes it. Older
  phones keep working, and a new phone still shows the plan from an older server. (#35, #28)
- **On the phone, select a bill's, income source's or envelope's name for its actions.** Edit,
  Retire, Archive and Delete open from the name as well as from the small ⋮. (#34)

### Fixed

- Dropped a third-party testing library we no longer trust. Nothing you see changes.

### Upgrading

- Nothing you recorded changes. Existing links between envelope entries or bills and transactions
  stay links: undoing one never deletes the transaction. An older phone keeps working as before.
- **On a phone that hasn't updated yet**, Mark due, Skip and Forget on a bill, and deleting an
  envelope entry, now also delete the transaction that payment or entry recorded — even when the
  web or a newer phone recorded it. The old phone doesn't say so; the transaction is simply gone
  from the account. Update the app before undoing a payment you recorded from an account.
- **Upgrade the server before installing the new phone build.** Against an older server, the new
  app's **Paid with**, **Paid from** and **Envelope** are refused with "Some of what you entered is
  not valid"; leaving them on "Not from an account" or "No envelope" still works.

## [0.2.0] - 2026-11-28

### What's new

- **Income keeps its history.** A raise or a pay cut now applies from the date you choose ("From
  when?"), so the months before it keep the pay you really had. Retiring an income source asks for
  its last day, and it keeps counting in the months it was paid. (#21)
- **Pay that varies.** An income source can be hourly: your take-home rate and the fewest and most
  hours you work a week. Plans use the low end, so they never count on overtime. (#20)
- **Each paycheck has its own row.** Mark a paycheck as received when it lands, with the deposit if
  you have one, or undo it. A month's income is what arrived plus what is still to come.
- **Admin shows the version** your server runs, and the phone shows its own under More → About.
  After an upgrade, `deploy/upgrade.sh` prints what changed. (#32)
- **The owl.** Budget Owl has its own icon on your phone's home screen and in your browser tab.
- The guide for running Budget Owl on Proxmox is rewritten around what one person does, from making
  the VM to moving backups off it.

### Fixed

- Pressing Escape on the category, envelope or log-spend dialog no longer stops it from opening
  again until you reload the page. (#14)
- Transactions and envelope meters are readable in the dark theme. (#15)
- A phone screen no longer stays on "loading" when the app cannot save what it just fetched. (#16)
- "I paid it" records the day it is where you are, not on the server's clock, so a bill paid on the
  morning of the 1st no longer lands in the month before. (#17)
- Dates no longer show a day early in the Americas: a bill due on the 1st says the 1st. (#25)
- The debt plan's table of debts is readable, and a debt the plan has not ranked yet shows when it
  would be paid off on its own payment instead of "No date yet". (#26)
- Edit forms show amounts as you entered them, `4270`, not `4270.0000`. (#27)
- When a pay change is refused (for example, new dates that would leave a received paycheck
  outside them), both apps say what the problem is and what to do.

### Upgrading

- Run `deploy/upgrade.sh` as usual. It backs up first. When the new version starts it adds the
  income history to your database; every income source you already have keeps its amount, as fixed
  pay with no start date.
- **Upgrade the server before you install the new phone app.** The new app sends things an older
  server does not understand. The older phone app keeps working with the new server.
- The new phone app installs over the old one.
- This upgrade runs the previous `deploy/upgrade.sh`, so it does not print these notes, and Admin
  shows `0.2.0` without a commit. Upgrades from here on do both.
