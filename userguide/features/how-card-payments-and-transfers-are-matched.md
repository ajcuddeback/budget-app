# How card payments and transfers are matched

When you pay a credit card from your bank, or move money between two of your accounts, the bank
sends two transactions: money leaving one account and money arriving in the other. They often
arrive a day or two apart. When both accounts are linked to your bank, Nightjar Budget matches the two
for you, so the payment isn't counted as spending and income.

## Before you start

- Both accounts are **linked to your bank** (see [Link your bank accounts](link-your-bank-accounts.md)).
- You are an **Owner** or a **Member** to answer or undo. A **Viewer** sees the same lines and
  questions, with no buttons.

## What Nightjar Budget does on its own

After each sync, Nightjar Budget looks for two transactions that are the same money: in two different
linked accounts, the same amount going out of one and into the other, no more than 5 days apart.

- **When there's exactly one match, and it's clearly a payment or a transfer**, it pairs them. They now show as **Between your accounts**,
  and each keeps the date its bank gave it. A payment into a credit card also pays off the card's
  oldest unpaid purchases, as **Pay a card** does. Pairing a card payment yourself does the same.
- **When there's more than one, or it isn't clear**, it never guesses. It asks you (below). A
  card payment is clear when the card's line says it's a payment. A move between two
  bank accounts is clear when neither side has a category yet, or when the money that left says
  it's a transfer and one side names the other account by its last four digits, such as
  **Overdraft: To Joint Checking 4412**. For that, add the last four digits to each account (see
  [Add an account](add-an-account.md)), and give each account different ones. If a rule gave one
  side a category, **Undo** puts that category back.
- **If you split a matched pair yourself**, Nightjar Budget never pairs those two again.
- **Refunds, rewards, cash back and interest** on a card are never matched.
- Transactions you typed in or imported from a file are never matched on their own. Pair those
  yourself with [Pair two rows into a transfer](pair-two-rows-into-a-transfer.md).

## See what was matched, and undo one

1. On **Home**, find the line **Nightjar Budget matched 1 thing from your bank** and select **Review**.

   ![Home, with the line Nightjar Budget matched 1 thing from your bank.](../images/how-card-payments-and-transfers-are-matched--home.png)

   You see **Needs you**. Under **Done for you**, each match says what it was, for
   example **Paired the $500.00 card payment from Everyday Checking (Aug 18, 2026 to Aug 16, 2026)**.

2. If a match is wrong, select **Undo**.

   ![Needs you, listing the $500.00 card payment from Everyday Checking with Undo.](../images/how-card-payments-and-transfers-are-matched--review.png)

   You see **Undone. Both are back as they were.** Both transactions are ordinary again, with the
   payee and category they had, and Nightjar Budget never pairs those two again.

To stop seeing the line on Home without undoing anything, select **Hide**.

## Answer "Which account paid this?"

When a card payment could have come from more than one of your accounts, it waits in **Needs you**.

1. Go to **Needs you**: select **Review** on Home, or open it from **Banks** or your weekly check-in.

2. Under **Which account paid this?**, select **Choose the account**, then the account it came from.

   ![Which account paid this?, with Emergency Fund and Everyday Checking to choose from.](../images/how-card-payments-and-transfers-are-matched--choose.png)

   You see **Paired. It now counts as money between your accounts.**

If none of them is right, select **None of these**. Nightjar Budget won't ask about that one again.

## Answer "Is this a transfer to …?"

When money left one of your bank accounts and the same amount arrived in another, but Nightjar
Budget isn't sure (say, a rule gave one side a category), **Needs you** asks about the money that
left, for example **Is this a transfer to Joint Checking?**

1. Select **Yes, pair them** if it was money moving between your accounts.

   You see **Paired. It now counts as money between your accounts.** Neither side counts as
   spending or income any more.

2. Select **No** if it wasn't. Nightjar Budget won't ask about that one again.

## A card payment that's waiting

Sometimes the card's side arrives first. For up to 5 days, the payment shows in **Transactions**
as **Card payment · waiting for your bank account** instead of **Needs a category**. Nightjar Budget
knows it's a card payment and is waiting for the money leaving your bank account to sync.

![A Travel Card payment in Transactions, marked Card payment · waiting for your bank account.](../images/how-card-payments-and-transfers-are-matched--waiting.png)

Select it to see when Nightjar Budget will ask. When the payment leaving your bank account syncs, Nightjar
Budget pairs the two on its own. It doesn't know which account paid until then.

It works the other way round too. When the payment leaving your bank account arrives first, and
the card is linked, it shows as **Card payment · waiting for the card's side** for up to 5 days,
until the card's side syncs and the two are paired. Until then it still counts in the month's
figures. If the card's side never comes, it becomes an ordinary transaction again.

If nothing arrives in that time, **Needs you** asks **Paid from an account Nightjar Budget doesn't
track?**

1. Select **Yes, mark it** if you paid it from an account you don't keep in Nightjar Budget.

   ![Paid from an account Nightjar Budget doesn't track?, with Yes, mark it and No.](../images/how-card-payments-and-transfers-are-matched--outside.png)

   You see **Marked as paid from outside. Card charges stay unpaid.** The payment stays on the
   card and no longer asks for a category. No other account changes, and the card's purchases are
   not marked paid, so their reminders keep coming.

Select **No** if it's something else, such as a refund. Nightjar Budget stops asking about it.

## On the phone

The same line shows on **Home**. Select **Review** to open **Banks**, where **Matched from your
bank** and the questions sit above your connections.

![Home in the app, with the line Nightjar Budget matched 1 thing from your bank.](../images/how-card-payments-and-transfers-are-matched--phone-home.png)

![Banks in the app, with Matched from your bank and Undo above Needs you.](../images/how-card-payments-and-transfers-are-matched--phone.png)

## Things that can go wrong

- **"That changed since you looked. Check the list again."** Someone else answered, or a new sync
  matched it first. The list is read again; answer what's still there.
- **"That was changed since it was matched. Undo the card payment instead."** More purchases were
  paid with that card payment after it was matched. Undo the payment from the card's page.
- **A payment older than 30 days isn't matched.** Pair it yourself with
  [Pair two rows into a transfer](pair-two-rows-into-a-transfer.md). The other half is listed
  first there, marked **Same amount**.
- **A move between your accounts wasn't paired.** Check the amounts are exactly the same and no
  more than 5 days apart. Open the transaction and select **This is a transfer…**: the likely other
  half is listed first, marked **Same amount**.

## Related

- [Answer "Same one?" questions from your bank](answer-bank-questions.md)
- [Pay a card](pay-a-card.md)
- [Sync your bank and check balances](sync-your-bank-and-check-balances.md)
