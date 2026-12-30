# UX clarity

Every screen Nightjar Budget shows is read at a glance, often by someone tired, sometimes by someone who
did not set the app up. The owner, on 0.8.0: *"The UX needs to be clear by default!"* and, before
it, *"Please make it user friendly and not overly complicated."* These rules say what that means.
They apply to the web and the phone alike, and to every change that adds or alters a line on a
screen. `design/README.md` "Copy" sets the lengths; this guide sets the content.

Each rule has one bad and one good example, taken from this app.

## The rules

1. **Clear by default.** The first view answers the question a person came with, with no tap,
   no ⓘ and no guide. Explanations of how a figure is worked out may sit behind ⓘ; what the figure
   *is* may not.
   - Bad: an investment that said only *"From your bank on Dec 24"*, leaving the owner unsure
     whether the bank was being asked at all.
   - Good: *"Your bank's latest figure is from Dec 24"* and *"Checked with your bank today at
     3:12 PM"*.

2. **One fact per line.** A line says one thing. Two facts joined by a full stop or a dot are two
   lines, or one of them goes.
   - Bad: *"From your bank on Dec 24, 2026. This is what it's worth; no money moved."*
   - Good: *"Your bank's latest figure is from Dec 24, 2026"*.

3. **Plain household words.** No accounting, banking-system or developer terms: not *transfer leg*,
   *occurrence*, *anchor*, *valuation*, *provider*, *sync failed (status 502)*. Say what happened
   and what to do. Labels about 40 characters, sentences under 90 (`tools/copy-check.sh`).
   - Bad: *"Valuation source: BANK. No ledger rows written."*
   - Good: *"Couldn't reach your bank since Dec 23. See Bank connections."*

4. **Every switched-on feature has a visible way in, where the person would look.** When an
   administrator turns something on, the household finds it on the screen it is about, without a
   guide. One quiet line is enough; never a new menu.
   - Bad: *Estimate its value for me* only under Value history → About this car → Edit details.
   - Good: the car's own row on Assets says *"Estimate its value from what you paid"*, and tapping it
     opens that form with the box ticked.

5. **Every bank-derived figure says when it is from, and when we last checked.** Those are two
   facts: the bank's own date for the figure, and Nightjar's last successful sync. Show both only
   where they differ (a figure dated today and checked today needs one line). A check that is
   failing or stale says so in place of the time. The Banks page says when the next automatic check
   is. Times are the viewer's own.
   - Bad: *"Synced 2 hours ago"* under a balance the bank last moved three days ago.
   - Good: *"Your bank's latest figure is from Dec 22"* · *"Checked with your bank today at 9:04 AM"*.

6. **By-hand accounts and debts say so, and say what keeps them current.** Not every account can
   connect to a bank (a mortgage often cannot). Once a household links any account, each one that is
   not linked says it is kept by hand, in one quiet line on its row. A debt no bank keeps says it is
   kept by you, with the action that keeps it current beside it. An estimate says it is one and how
   to make it a real figure.
   - Bad: an unlinked checking account beside two synced ones, saying nothing.
   - Good: *"Not connected to your bank. Add its transactions yourself."*; *"Kept by you, not your
     bank. Log each payment, or mark its bill paid."* [Log a payment].

7. **Ask only when the evidence isn't certain.** What the app can tell for sure, it does, and says
   so once ("Nightjar Budget matched 3 things from your bank · Review", with Undo). Anything it has to ask
   goes into the one *Needs you* list, never a feature's own banner, badge or toast. Home shows it as
   one line with a count.
   - Bad: a card per feature on Home, each asking about the same bank row.
   - Good: *"3 things need a look"*, one line, opening *Needs you*.

8. **No new screens or menus when a line or a toggle will do.** Put things where the person already
   looks: the account, the bill, the asset, Home's one inbox line, Admin's list of switches. At most
   one new control per screen; more go behind *More options* or into the existing form. Defaults
   over settings: add a setting only when the owner asked for one.
   - Bad: a new *Estimates* page listing every home and car.
   - Good: one line on the home's row, and the address note inside the form it already has.

9. **Both clients the same.** The web and the phone show the same lines, in the same order, under
   the same conditions, including what a `VIEWER` sees (figures, no actions). Check the 390 px phone
   screenshot first: if it feels crowded, cut. Light, dark and both viewports are one change, not
   three.
   - Bad: *"Last synced Dec 25, 3:12 PM"* on the web and *"Last synced 2 hours ago"* on the phone.
   - Good: *"Checked with your bank today at 3:12 PM"* on both.

## Proving it

In the PR, list every visible line added or removed per screen, and the phone and desktop
screenshots you read (`docs/guides/ui-validation.md`). Removing clutter you find on the way is
welcome; say what went.
