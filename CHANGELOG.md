# Changelog

What changed in each version of Budget Owl, newest first, for the person who runs it. The format
follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/); version numbers follow
[Semantic Versioning](https://semver.org/). `deploy/upgrade.sh` prints the sections that are new
to you after an upgrade.

Admin → This instance shows the version your server runs. A number such as `0.2.0+1a2b3c4` means
a build from between two releases: version 0.2.0 plus the changes made since, up to commit
`1a2b3c4`.

## [Unreleased]

### What's new

- **Credit cards have a page of their own**, on the web and on the phone: what the card owes, how
  much of your limit that is, each purchase not yet paid with how long it has waited, and recent
  payments. **Pay from…** records one transfer from the account you choose and ticks off the
  oldest purchases it covers; you can change the ticks, or **Pay the whole balance**. **Undo**
  returns the purchases to unpaid. **Log interest** and **Log annual fee** record them on the card
  under *Interest & fees*. A card can now have a credit limit, statement day, due day and APR, and
  **Add to debt plan** puts it in the plan owing what the card owes. See
  [Pay a credit card](userguide/features/pay-a-credit-card.md).

### Upgrading

- Purchases on a card recorded before this version are not listed as unpaid; the card's balance is
  unchanged and paying the whole balance still pays them. Debts already linked to a card keep their
  own balance. Update the server before the phone.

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
  setting your plan, its minimum stays in the plan and rolls down, so no other date slips: *"Extra $260 · plus $185 freed
  from Visa"*. Archiving or deleting a debt takes its minimum out. **Balance to zero** adds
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
