# Pay a credit card

A credit card has a page of its own. It shows what the card owes, how much of your limit that is,
and every purchase on it that hasn't been paid yet, with how long it's been waiting. When you pay
the card, you say which account the money came from and which purchases it paid, and Nightjar Budget
records the payment in both accounts in one step.

**A purchase on a card is unpaid until a payment covers it.** Paying ticks it off. Paying part of
it leaves it unpaid, showing what's still owed.

## Before you start

- You need a credit card account. If you haven't added one, see
  [Add an account](add-an-account.md) and choose **Credit card** as the type. There you can also
  give its **credit limit**, **statement day**, **payment due day** and **APR**; all are optional.
- You need to be an **owner** or a **member** to pay, log interest or add the card to your debt
  plan. A **viewer** sees the card's page and can't change anything on it.
- Purchases recorded before your instance was updated to this version aren't listed as unpaid. The
  card's balance still includes them, and **Pay the whole balance** still pays them.

## Steps

1. Select **Accounts** in the menu on the left, then select the card's name.

   ![The Accounts screen with the Travel Card •8820 link circled.](../images/pay-a-credit-card--accounts.png)

2. Read the card's page.

   ![The Travel Card's page: it owes $318.44, 6% of a $5,000.00 limit; two unpaid items, City Transit unpaid 15 days and Corner Kitchen unpaid 11 days; and no payments yet.](../images/pay-a-credit-card--card.png)

   - **Owes** is the card's balance, and under it how much of your limit that is.
     With a limit, the page also shows what's still available and a short note as the card fills
     up. See [See how much of your limit you use](see-how-much-of-your-limit-you-use.md).
   - **Unpaid items** is what the purchases still waiting add up to.
   - **Payment due** and the **APR** appear when you've given them.
   - **Unpaid** lists each purchase, oldest first, with how many days it has waited.

3. Select **Pay from…**, choose the account the money comes from, and type the amount.

   ![The Pay Travel Card window with $80 typed: City Transit, $62.00, is ticked and Corner Kitchen, $41.20, is not.](../images/pay-a-credit-card--pay.png)

   The oldest purchases the amount covers in full are ticked for you. You can tick or untick any
   of them. Whatever the amount has left over goes to the oldest purchase you didn't tick. If the
   ticked purchases come to more than the amount, Nightjar Budget says so and won't save until you fix
   it.

   **Pay the whole balance** types in everything the card owes and ticks every purchase.

4. Select **Record payment**.

   ![After paying $80: City Transit is gone from Unpaid, Corner Kitchen still owes $23.20 of $41.20, and the payment from Everyday Checking is listed with Undo.](../images/pay-a-credit-card--paid.png)

   The payment is one transfer: the money leaves the account you chose and arrives on the card. In
   **Transactions**, each purchase it paid says **Paid**, with the account and the date.

## Bills you pay with the card

A bill whose **Paid from** is the card (see [Add a bill](add-a-bill.md)) is listed on the card's
page under **Bills paid with this card**, with what they come to this month.

![Bills paid with this card: the Phone bill, $120.00, and $163.10 this month.](../images/pay-a-credit-card--bills.png)

When you mark one paid, the payment becomes an unpaid purchase on the card, like anything else you
bought with it, until you pay the card. What's left this month doesn't change: the bill already
counts there.

## Log interest or the annual fee

When your statement charges interest or the yearly fee, select **Log interest** or **Log annual
fee** on the card's page, type the amount and the date it was charged, and select **Log it**. It's
recorded on the card as spending under **Interest & fees**, and it's an unpaid item like any
other.

![The Log interest on Travel Card window, with 4.85 typed in.](../images/pay-a-credit-card--interest.png)

## Add the card to your debt plan

Select **Add to debt plan**, give the card's minimum payment, check the APR, and select **Add to
debt plan**. From then on the plan counts what the card owes as its balance, and follows the card's
spending and payments. You pay it from the card's page or from **Transactions**, not from the debt plan. Each payment is counted. See [Pay a card](pay-a-card.md). Afterwards the card
page links to it as **In your debt plan**.

![The Add Travel Card to your debt plan window: minimum payment 35, APR 22.9.](../images/pay-a-credit-card--add-to-plan.png)

You can also pay a card, or several at once, from **Transactions**. See [Pay a card](pay-a-card.md).

## Get a reminder on your phone

In the mobile app, when purchases on a card have been unpaid for 5 days, your phone shows one
notification for that card at 9 in the morning, such as **Time to pay a card** with **3 card charges
unpaid for 5 days**. It doesn't show amounts or shops, so nobody glancing at your lock screen learns
anything. Tap it to open the card's page. If several cards are due on the same day, Android stacks
their reminders together.

To see which card it is, turn on **Name the card in reminders** (below). The reminder then names
the card, such as **Time to pay Travel Card** with **3 charges unpaid for 5 days**. It still never
shows an amount. If you've turned on **Include names and amounts** in your notification settings
(see [Get reminders on your phone](get-reminders-on-your-phone.md)), the card is named too. When
both are off, the next reminder names no card.

You get one reminder per card for each day's purchases, and none once they're paid. The first time
there's something to remind you about, your phone asks whether Nightjar Budget may send notifications.

To turn reminders off, or back on:

1. In the mobile app, select **More**, then **Preferences**.
2. Under **Reminders and calendars**, switch **Card reminders** off or on.

   ![Preferences in the mobile app, with Card reminders switched on and Name the card in reminders off below it.](../images/pay-a-credit-card--phone-reminders.png)

   The setting is for this phone only. If you said no to notifications, the switch stays off and
   tells you to allow them in your phone's settings.

To have reminders name the card:

1. In the mobile app, select **More**, then **Preferences**.
2. Under **Card reminders**, switch on **Name the card in reminders**.

   It shows only while **Card reminders** is on.

   ![Preferences in the mobile app, with Name the card in reminders switched on under Card reminders.](../images/pay-a-credit-card--phone-reminder-names.png)

   The next reminder names the card. Anyone who picks up your phone can read it on the lock
   screen, so it's off at first. This setting is for this phone only: your other phones and the
   people you share the household with each choose for themselves.

A **viewer** doesn't get reminders, because they can't pay the card.

A reminder can still arrive for a purchase paid on another device if you haven't opened the app
on this phone since. Opening the app before then cancels it.

Card reminders come from the app itself, so there's nothing to set up. Reminders about bills, debt
payments and bank sync are separate: see [Get reminders on your phone](get-reminders-on-your-phone.md).

## Undo a payment

Under **Recent payments**, select **Undo** beside the payment and confirm. The payment is deleted
from both accounts, and the purchases it paid are unpaid again.

A purchase a payment has paid can't be deleted or have its amount changed until you undo that
payment. Nightjar Budget tells you so if you try.
