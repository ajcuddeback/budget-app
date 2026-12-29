# Add a debt

Tell Nightjar Budget what you owe — a card, a car loan, a student loan — and it works out when each one
is gone and which to attack first. Everything comes off your own statement; nothing here needs a
bank connection.

## Before you start

- You need to be an **owner** or a **member**. A **viewer** sees every debt and every figure, and
  can't add one.
- Have the statement in front of you. You need the balance, the date that balance was true, the
  annual rate and the minimum payment.

## Steps

1. Select **Plans** in the menu on the left, then **Debt plan**.

2. Select **Add a debt**, at the top right of the page.

   ![The top of the Debt plan page, with the Add a debt button circled beside Pay a card.](../images/add-a-debt--add-button.png)

   If this is your first one, the page says **No debts. Nothing to plan.** and the button is in
   that card too.

   ![The Debt plan page with no debts: No debts. Nothing to plan., the note about a minimum that is already a bill, and an Add a debt button circled.](../images/add-a-debt--empty.png)

3. Enter a name in **What you call it**.

   ![The Add a debt window with What you call it, Type and Who you owe it to filled in, and Balance now below them.](../images/add-a-debt--form-top.png)

   Whatever you'd say out loud — "Visa", "Car loan". **Type** starts on **Credit card**; change it
   to **Line of credit / overdraft**, **Car loan**, **Student loan**, **Mortgage**,
   **Personal loan** or **Medical**, or to **Other loan** if none of those fit. A credit card and a
   line of credit are balances that can go up again; every other type is a loan you pay down. The
   type shows beside the lender's name on the debt's row, under the name you gave it, even when
   the two are the same.
   **Who you owe it to** is optional, and it's the lender's name off the statement. So is **Where
   to pay**: the lender's web address, starting `https://`. The debt's page then says **Pay at**
   and the site, and opens it in a new tab. A debt paid by a bill shows the bill's address if it
   has none of its own.

4. Enter the balance in **Balance now**.

   Digits and a dot — `1240.00`. No minus sign: this is what you owe, and Nightjar Budget already knows
   which way it points.

5. Set **The date that balance was true**.

   ![Balance now filled in with 1240.00 and The date that balance was true circled, with the note that the balance and its date travel together.](../images/add-a-debt--balance.png)

   This is the date on the statement, not today. The balance and its date travel together so that
   every later figure can say where it came from — see
   [Confirm what you owe](confirm-what-you-owe.md).

6. Enter the **Annual rate**.

   The percentage the statement prints — `29.9`, not `0.299`. Zero is a real rate on a promotional
   card and is accepted.

7. Enter the **Minimum payment**.

   ![Annual rate set to 29.9 and Minimum payment set to 45 circled, each with its hint underneath.](../images/add-a-debt--rate-and-minimum.png)

   What the lender asks for each month. This never changes this debt's own forecast — it's the
   floor your plan pays while it attacks something else.

8. Fill in **What it started at**, **Held at** and **Currency**, or leave them.

   All three are optional. **What it started at** is only used to show how far you've come; left
   blank, no progress figure appears rather than a misleading 0%. **Held at** is only for a debt
   on a credit card, so it lists your cards; leave a loan or a mortgage on **Not tracked here**,
   which is the ordinary answer.

9. Choose **The bill that pays its minimum**.

   ![The bill that pays its minimum set to Car payment, with the note that saying which bill means the minimum is counted once.](../images/add-a-debt--bill-link.png)

   **This is the one to get right.** If the minimum already goes out as a bill — a car payment, say
   — name that bill here and it is counted once instead of twice. Nightjar Budget never guesses this from
   a name or an amount, because the figure it decides is
   [what you have left this month](see-whats-left-this-month.md). If no bill covers it, leave
   **No bill covers it**.

10. Select **Save**.

    You'll see **Debt added.** and the debt in **Your debts**, with its rung, when it clears and
    what it's paying.

## What you'll see

The new debt takes its place in the ladder straight away, and every date on the page is worked out
again. A debt whose minimum is more than the whole plan can cover still appears — Nightjar Budget ranks
it and says what it can, rather than refusing the figures you gave it.

## When the bill pays more than the minimum

A mortgage bill often carries more than the loan: escrow for taxes and insurance, mortgage
insurance, fees. Until you say what the rest is, Nightjar Budget counts only the minimum toward the loan,
and the debt's own page asks:

![The What the bill pays card: Your $2,100.00 bill is $753.32 more than the $1,346.68 minimum. What is the rest?, with boxes for Escrow, Mortgage insurance and Fees, each payment, and Save what the bill pays.](../images/add-a-debt--split-question.png)

1. Open the debt from **Your debts**, then open the **Terms** tab.
2. Under **What the bill pays**, enter what each payment carries in **Escrow, each payment**,
   **Mortgage insurance, each payment** and **Fees, each payment**. Leave a box empty for none.
3. Select **Save what the bill pays**.

Whatever you don't name is counted as extra toward the loan. With $600.00 of escrow, the card then
reads, with a line below it that adds up your extra each month, here
*"Extra each month: $153.32 from the bill + $0.00 on your own."*:

![The What the bill pays card once answered: $2,100.00 payment: $1,500.00 to the loan ($153.32 extra). The rest of each payment: $600.00 escrow. Paid once a month, on the bill's date.](../images/add-a-debt--split-answered.png)

A bill paid every two weeks pays 26 times a year, so two months a year have three payments, and
the plan counts them in the months they fall.

The **Overview** tab then gives both dates, on the debt's own payment and in your plan, under
**Balance now**:

![The line reading Gone by February 2047 on its own payment · January 2046 in your plan (roll-over from June 2032).](../images/add-a-debt--both-dates.png)

If you entered **Original term, in months** in **Edit terms**, the **Loan terms** card on the
**Terms** tab also checks your minimum against the usual loan formula and says when they differ:

![The Loan terms card for the mortgage, ending with the line saying the formula gives $1,439.14 for $250,000.00 over 360 months at 5.625%, while your minimum is $1,346.68.](../images/add-a-debt--formula.png)

Your minimum is always what the plan uses.

## Changing a debt's terms later

Select **Edit terms**, on the debt's row in **Your debts** or at the top of its own page. It's the
same window, with one extra box.

![The Edit terms window with the Estimate the rate tick box circled, above the annual rate.](../images/add-a-debt--edit-terms.png)

Tick **Estimate the rate** and Nightjar Budget works the rate out from your other figures and
marks it **Estimated**. Your own figure is removed. Untick it to go back to entering one yourself.

The same window has a few boxes you can leave empty:

- **Your own extra each month**: an amount you pay on top of this debt's minimum every month,
  outside the plan's extra. On a debt paid by a monthly bill whose split you have confirmed, this
  box is named **Extra you pay on top of the bill**, and **Extra from your bill** sits above it,
  read-only, with what the bill already pays above the minimum, for example *$153.32 a month*.
  Leave the box below empty unless you pay more than that separately; typing the bill's extra there
  counts it twice.
- **Original term, in months**: from the loan papers, 360 for 30 years. Used only to check the
  minimum.
- **Don't roll money onto this debt**: the debt keeps its own payment, and money freed by other
  debts goes to the next one instead.

Change the rate, the minimum, the escrow or your own extra, and the window asks **From which
month?** Earlier months keep the terms they had, which is how you record a refinance or an escrow
rise. See [Change a bill or debt from a date](change-a-bill-or-debt-from-a-date.md).

## Things that can go wrong

**"I don't know the rate."**
Leave **Estimate the rate** ticked when you edit the debt, and give Nightjar Budget the payment
you're making and the date it's due to be gone instead. It works the rate out from those. An
installment loan statement often prints a payment and a term but never names the rate.

**"The balance it shows isn't the one on my statement."**
Nightjar Budget estimates between statements, and says so on the debt. Put the real figure in with
**Confirm the balance** — [Confirm what you owe](confirm-what-you-owe.md).

**"My minimum is counted twice."**
The debt and the bill don't know about each other until you say so. Select **Edit terms** and set
**The bill that pays its minimum**.

**"There's no Add a debt button."**
Your role is **Viewer**. You can read the whole plan, and an owner or member adds the debts.

## Related

- [Choose how to clear your debts](choose-how-to-clear-your-debts.md)
- [Change a bill or debt from a date](change-a-bill-or-debt-from-a-date.md)
- [Log a payment against a debt](log-a-debt-payment.md)
- [Confirm what you owe](confirm-what-you-owe.md)
- [See what's left this month](see-whats-left-this-month.md)
