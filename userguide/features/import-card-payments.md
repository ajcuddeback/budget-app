# Answer the questions an import asks

Sometimes a statement line looks like something you already have. Sometimes it is a payment to a
credit card. Nightjar Budget never decides these for you. It asks, on the preview, before anything is
added.

This page covers both. It picks up from step 5 of
[Import a bank statement](import-a-bank-statement.md).

## Before you start

- You have chosen a file and selected **Preview the import**.
- You are an **owner** or a **member**. A **viewer** can't import.

## "Same one?" for a line that looks like one you typed

The summary counts these as **looks like one you typed**. They sit under **Needs a look**, in a
group called **Same one?**.

![The Needs a look section. Under Same one? are two rows, each with the statement's line above the one you recorded. Greenfield Market has Same one, New one and Skip. City Transit has only New one and Skip.](../images/import-card-payments--attention-section.png)

Each one shows two lines:

- **On the statement** is what the bank says.
- **You recorded** is the row already in Nightjar Budget.

Nothing is imported until you answer. **Skip** is chosen for you.

1. Find the row under **Same one?**.

   ![One row: On the statement, Aug 21, 2026, GREENFIELD MKT #12, -$92.15. You recorded, Aug 20, 2026, Greenfield Market, -$92.15. Same one, New one and Skip, with Skip chosen.](../images/import-card-payments--same-one.png)

2. Choose one answer.

   - **Same one**: it's the row you recorded. Nothing new is added. Your row keeps its category
     and note, and takes the statement's date.
   - **New one**: it's a second, separate purchase. It is added as a new row.
   - **Skip**: leave it out. This is what you get if you don't answer.

   When you choose **Same one**, a line under it tells you what will happen.

   ![The same row with Same one chosen. Underneath: Your row keeps its category and note, and takes the statement's date.](../images/import-card-payments--same-one-chosen.png)

   On some rows the line says **Your row keeps its category, note and date.** Then the date
   stays as you recorded it.

### Why Same one is sometimes missing

![A row with only New one and Skip. Underneath: The recorded row came from a statement, so it can't be matched again.](../images/import-card-payments--no-same-one.png)

You see only **New one** and **Skip**, and a line saying **The recorded row came from a statement,
so it can't be matched again.**

The row you recorded was itself brought in from a statement. It is already matched to one bank
line, so it can't be matched to a second. If this line really is a second purchase, choose **New
one**. If it isn't, choose **Skip**.

## A payment to a credit card

If a line in your checking statement looks like a payment to a card, it appears under **Card
payments**. Nightjar Budget records it as a payment to that card. It is a transfer, not spending. See
[Pay a card](pay-a-card.md).

![The Card payments section. The first payment, $300.00 on Aug 26, 2026, has Travel Card chosen and marked suggested. The second, $150.00 on Aug 28, 2026, has nothing chosen. Under them: Only the first 500 card payments are asked about, and Answer 1 more to import.](../images/import-card-payments--cards-section.png)

Every payment asks **which card?** The import button stays greyed out until you answer them all.
A note under the list says how many are left, such as **Answer 1 more to import.**

### When a card is suggested

![A card payment with Travel Card •8820 chosen and marked suggested, then Amex Gold •1005, Split across cards and Not a card payment.](../images/import-card-payments--card-suggested.png)

One card is already chosen and marked **suggested**. Nightjar Budget picked it from the card's last
four digits, from a rule you saved before, or from the bank's name.

1. Check the card.
2. Leave it, or choose another card.

### When no card is chosen

![A card payment with nothing chosen: Travel Card •8820, Amex Gold •1005, Split across cards and Not a card payment.](../images/import-card-payments--card-choose.png)

Choose one of these:

- A card, such as **Travel Card •8820**. Only your open cards in the same currency are listed.
- **Split across cards**, if one payment went to more than one card. See below.
- **Not a card payment**, if this line isn't one. It is imported as an ordinary row.

### Split a payment across cards

1. Choose **Split across cards**.

   Two rows appear: **Card for part 1** with **Amount for part 1**, then the same for part 2.

   ![Split across cards chosen. Part 1 is Travel Card with 100 entered. Part 2 is Amex Gold with nothing entered. Underneath: Left to assign: $50.00.](../images/import-card-payments--card-split.png)

2. Choose a card in each **Card for part** box.

3. Enter an amount in each **Amount for part** box.

   A line under them says **Left to assign** and what is missing. The import button stays greyed
   out until the parts add up to the whole payment.

   ![Part 1 has 100 and part 2 has 50. Underneath: The parts add up.](../images/import-card-payments--card-split-done.png)

4. Check that it says **The parts add up.**

To split across more cards, select **Add a card**. To drop one, select **Remove part**.

### When the card's own statement already has it

Say you imported the card's statement first. It already has the payment as money coming in. You
don't want it twice.

![A card payment with Travel Card chosen. Underneath, a ticked box: Same payment as the one on Travel Card on Aug 25, 2026.](../images/import-card-payments--pair-bank.png)

A box appears under the card list: **Same payment as the one on Travel Card on Aug 25, 2026**. It
is ticked.

- Leave it ticked to join the two rows into one payment.
- Untick it to add a new row.

You see the same thing from the card's side. Import the **card's** statement after the checking
one, and the incoming line asks **same payment?**

![A line asking: Payment from Everyday Checking on Aug 26, 2026: same payment? $300.00. Same payment, and Not the same, which is chosen.](../images/import-card-payments--same-payment.png)

Choose **Same payment** to join them. **Not the same** is chosen for you.

A split is never joined this way.

## Finish the import

1. Answer every question.

2. Select the button at the bottom. It reads, for example, **Import 8 transactions into Everyday
   Checking •4417**.

   ![The button at the bottom of the preview, circled: Import 8 transactions into Everyday Checking •4417, beside Start over.](../images/import-card-payments--confirm.png)

   The page tells you what happened. Along with the usual message you see lines such as **Matched to
   rows you'd recorded: 1.** and **Card payments recorded: 2.**

## A card's Import rules

When you choose a card for a payment, Nightjar Budget remembers the bank's wording. Next time that
wording comes up, it suggests the same card. It only suggests. You still confirm each one.

You see the rules on the card's page.

1. Go to **Accounts**.

2. Select the card's name.

3. Find **Import rules**.

   ![Import rules on the Travel Card page. Text: When an import sees this text, it suggests this card. You still confirm each one. Two rules, TRAVEL CARD EPAYMENT saved Aug 12, 2026 and ONLINE PMT TRAVEL saved Aug 14, 2026, each with a Remove button.](../images/import-card-payments--rules.png)

   Each rule shows the wording and when it was saved.

A split, or **Not a card payment**, doesn't save a rule.

### Remove a rule

If a rule suggests the wrong card, remove it.

1. Select **Remove** beside the rule.

   The rule goes from the list. The card's payments already recorded don't change.

   ![Import rules with one rule left, ONLINE PMT TRAVEL, and its Remove button.](../images/import-card-payments--rules-removed.png)

2. Do the same for any other rule you don't want.

When none are left, you see **No import rules yet. One is saved when you choose this card for a
payment in an import.**

![Import rules with no rules: No import rules yet. One is saved when you choose this card for a payment in an import.](../images/import-card-payments--rules-empty.png)

A **viewer** sees the rules but has no **Remove** button.

## Undo an import with these answers

Undo works as for any import. See [Undo an import](import-a-bank-statement.md#undo-an-import).
With these answers it also does this:

- A row you answered **Same one** goes back to how it was. It gets its old date and payee back.
- A card payment the import recorded is taken back, as if you'd undone it from the card.
- Two rows the import joined are split into two rows again.

### "Can't undo this import"

![A message: Can't undo this import. A card payment it wrote has since been used to pay other items. Undo that first, then try again.](../images/import-card-payments--undo-blocked.png)

You see: **Can't undo this import. A card payment it wrote has since been used to pay other items.
Undo that first, then try again.**

After the import, something else was paid off by one of its card payments. Nightjar Budget won't pull
the payment out from under it. Nothing was changed.

1. Go to **Accounts**, then the card's name.
2. Find the payment under **Recent payments**, and select **Undo**. See
   [Pay a card](pay-a-card.md).
3. Try **Undo this import** again.

## Things that can go wrong

**The import button is greyed out.**
A card payment has no answer yet. Look for the note **Answer 1 more to import.** and answer the
card questions.

**The parts don't add up.**
The note says **Left to assign** with an amount. Change an amount until it says **The parts add
up.**

**Only the first 500 card payments are asked about.**
Past 500, the rest are imported as ordinary rows. Import a shorter date range to avoid it.

**A payment went to the wrong card.**
Undo the import and import it again. Then remove the rule that suggested the wrong card.

## Related

- [Import a bank statement](import-a-bank-statement.md)
- [Pay a card](pay-a-card.md)
- [Pair two rows into a transfer](pair-two-rows-into-a-transfer.md)
- [Give a transaction a category](give-a-transaction-a-category.md)
