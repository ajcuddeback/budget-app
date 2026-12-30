# Track your investments

Keep a brokerage, retirement or other investment account in Nightjar Budget by what it holds: each fund
or share, how many you have, and its price. Its value follows the prices, counts towards your net
worth, and shows what's in it by type.

Recording what an investment holds never moves money. No account's balance changes when you add a
holding, buy or sell shares here, or set a price.

## Before you start

To add or change an investment, your role needs to be **Owner** or **Member**. A **Viewer** can
see every investment and its holdings, but can't change them.

## Add an investment

1. Select **Accounts** in the menu on the left, then **Things you own**, then **Add something**.

   The **Add an asset** window opens.

2. In **What it is**, choose **Investments**, and type a **Name**, like **Retirement brokerage**.

   **Value it at** is set to **From what it holds**. Choose **A value I type** instead if you'd
   rather type the account's total yourself.

   ![Add an asset with What it is set to Investments, the name Retirement brokerage, and Value it at set to From what it holds.](../images/track-your-investments--new.png)

3. Select **Add an asset**.

   You'll see _"Retirement brokerage added."_ On **Things you own**, your investment has its own
   card under **Investments**.

   ![The Investments group on Things you own: the Retirement brokerage card, its name to select, its value and where the value came from.](../images/track-your-investments--tab.png)

## Add what it holds

1. Select the investment's name on its card.

   The **Holdings** page opens. It shows the investment's value and where it came from.

   ![The value of Retirement brokerage: $19,680.36, from what it holds, with a note to type a price for each holding or ask your administrator about prices.](../images/track-your-investments--value.png)

2. Scroll to **Add a holding**. Choose its **Type**: **Fund**, **Stock**, **Bond**, **Other** or
   **Cash**.

3. Type the **Ticker or fund code** as your broker shows it, like **VTI**, **BRK.B** or **VFIAX**.
   **Name, optional** is for your own label.

4. Type the **Shares or units** you hold, and the date you've held them since in **Held since**.
   Part shares are fine, like **12.5**.

5. If prices don't arrive by themselves, type the **Price per share**. Otherwise leave it blank.

   ![Add a holding, filled in: type Fund, ticker VXUS, a name, 30 shares and the date held since, with Add holding below.](../images/track-your-investments--add.png)

6. Select **Add holding**.

   You'll see _"VXUS added."_ and it appears under **What it holds**.

For money waiting in the account uninvested, choose **Cash** as the type and type the amount. An
investment has one cash line.

## What you'll see

**What it holds** lists each holding with its shares, its price, where the price came from and
when, what it's worth, and how much that changed over the range you pick: **1 week**, **1 month**,
**3 months**, **1 year** or **All**.

![What it holds: AAPL, BND and VTI, each with its shares, its price, where the price came from and when, its value and its change over a month, then the cash line.](../images/track-your-investments--holdings.png)

A price says where it came from:

- **typed**: someone in your household typed it.
- **closing price**: your server looked it up. See
  [Turn on investment prices](turn-on-investment-prices.md).
- **from your bank**: your bank sent it.

**By type** shows how the investment splits between stock, bond, fund, cash and other, as a share
and an amount.

![By type: Stock 14% $2,694.36, Bond 22% $4,329.00, Fund 58% $11,407.00 and Cash 6% $1,250.00.](../images/track-your-investments--by-type.png)

## Record buying or selling, or set a price

1. Select **Details** beside a holding, like **VTI**.

   It opens to show **Bought and sold**: each entry, newest first. The last one reads **Owned
   before** and the date you added the holding, with what you held then. It doesn't say you bought
   them that day.

   ![VTI opened: Bought 2.5 with its date, and Owned before Mar 2, 2026 with 40 shares, then boxes to add a Bought or Sold entry, set a price and change its type.](../images/track-your-investments--details.png)

2. To record shares you bought or sold, choose **Bought** or **Sold** in **What happened**, the
   **Date**, and the **Shares or units**. Select **Add**.

   You'll see _"Entry added."_ The holding's shares change from that date.

3. To give it a price, type the **Date** and the **Price per share**. Select **Set price**.

4. To change its type, choose one in **Type** and select **Save type**.

To delete a single entry, select **Delete** beside it. If a sale or a later entry needs it, the
page says _"You'd be"_ how many shares short, and on which day, and nothing is deleted. To remove the whole holding and everything
recorded for it, select **Delete holding**.

## On the phone

Open **More**, then **Things you own**, and tap the investment's name under **Investments**. The
**Holdings** screen opens. Tap a holding to open it. **Add a holding** is at the bottom.

![What it holds in the app: AAPL, BND and VTI with their shares, price and change, then the cash line, and Add a holding.](../images/track-your-investments--phone.png)

![VTI opened in the app: Bought 2.5, and Owned before Mar 2, 2026 with 40 shares, then Bought or Sold, a date, Shares or units and Add.](../images/track-your-investments--phone-holding.png)

## If your bank values it

If you track a brokerage from your bank, the bank's balance is the investment's value, recorded
on every sync. Under the value, one line each:

- _"Your bank's latest figure is from"_ a date: the day your brokerage last valued the account.
  Markets close at weekends and on holidays, so this can be a day or two back.
- _"Checked with your bank today at"_ a time: when Nightjar Budget last heard from your bank. If it
  can't reach your bank, this line says _"Couldn't reach your bank since"_ a date instead.

When both are the same day, you see only the second. See
[Link your bank accounts](link-your-bank-accounts.md#an-investment).

![The value of an investment the bank sets: the day of the bank’s latest figure, when Nightjar Budget last checked with the bank, and a note that the bank sets this value on every sync.](../images/track-your-investments--bank.png)

If the bank also sends what the account holds, those holdings appear here marked **From your
bank**, and change when the bank says they did. You can still add your own.

## Net worth over time

Your net worth counts each investment at what it held on each day, at the price on that day. A
fund you bought in June isn't in May's figure.

## Things that can go wrong

**A holding says "No price yet".**
Nothing has given it a price. Type one under **Details**, or ask whoever runs your server to turn
on investment prices. Until it has a price it isn't counted in the value or in **By type**.

**"Enter a ticker of up to 15 letters, numbers, dots or dashes."**
Type the ticker without spaces, as your broker shows it.

**The value didn't change when I added shares.**
The holding has no price yet, or the investment is set to **A value I type**. Adding your first
holding to an investment you type the value of switches it to **From what it holds**.

**Prices only look up for US dollars.**
Prices your server looks up are in US dollars. For an investment in another currency, type the
prices.

## Related

- [Track what you own](track-what-you-own.md)
- [Link your bank accounts](link-your-bank-accounts.md)
- [Turn on investment prices](turn-on-investment-prices.md)
- [See your net worth](see-your-net-worth.md)
