import { expect, test } from '../../helpers/doc-capture.js';
import { mockApi } from '../../helpers/mock-api.js';

/**
 * Screens for the guide sell-an-asset-or-part-of-a-holding (#103): a metal holding's Buy and sell page
 * (Sell, Add more, History), what you paid, undo, and selling a whole home. The gold sovereigns
 * (`ast-0002`, 79.88 g) were owned before and sold 3 g with no price; the silver bars (`ast-0003`,
 * 20 troy oz) were bought for $500.00 out of Everyday Checking. `withHome` adds the Maple Street
 * house and `withSold` adds a sold flat and sold-out platinum.
 *
 * The mock keeps no account balances: what a sale does to an account is the backend's tests to
 * assert, and the guide says only what the screen says.
 */

test.beforeEach(async ({ page }) => {
  await page.setViewportSize({ width: 1280, height: 900 });
});

test('@doc sell part of a holding into an account', async ({ page, doc }) => {
  doc.guide('sell-an-asset-or-part-of-a-holding');
  await mockApi(page, { session: 'owner' });
  await page.goto('/assets/ast-0003/entries');
  await expect(page.getByRole('heading', { level: 1, name: 'Buy and sell' })).toBeVisible();
  await expect(page.getByTestId('holding-now')).toHaveText('20 troy oz');
  await doc.capture(
    'holding',
    'The Buy and sell page for the silver bars: 20 troy oz held, Sell and Add more buttons, and a History list with the one purchase.',
    { fullPage: true },
  );

  const sell = page.getByRole('button', { name: 'Sell', exact: true });
  await doc.capture('sell-button', 'The Sell button at the top of the Buy and sell page.', { highlight: sell, step: 1 });
  await sell.click();
  const dialog = page.getByRole('dialog', { name: 'Sell Silver bars' });
  await expect(dialog).toBeVisible();
  await doc.capture(
    'sell-empty',
    'The Sell Silver bars window before anything is typed in: How much to sell, Date sold, What you got, Into set to No account, and the note that no money will move.',
    { focus: dialog },
  );

  await dialog.getByLabel('How much to sell').fill('5');
  await dialog.getByLabel(/What you got/).fill('150');
  await dialog.getByLabel('Into').selectOption({ label: 'Everyday Checking' });
  await expect(dialog.getByTestId('money-note')).toHaveText("The amount is added to this account's balance.");
  await doc.capture(
    'sell-filled',
    "The Sell window filled in: 5 to sell, 150 got, Into Everyday Checking, and the note that the amount is added to that account's balance.",
    { focus: dialog },
  );
  await dialog.getByRole('button', { name: 'Sell', exact: true }).click();

  const notice = page.getByTestId('notice');
  await expect(notice).toContainText('Sold 5 troy oz for $150.00 into Everyday Checking.');
  await expect(page.getByTestId('holding-now')).toHaveText('15 troy oz');
  await doc.capture(
    'sold',
    'The Buy and sell page after the sale: the message Sold 5 troy oz for $150.00 into Everyday Checking with a gain, 15 troy oz held, and the sale at the top of the History.',
    { fullPage: true },
  );

  await page.getByRole('button', { name: /^Undo sale\s+Sold 5/ }).click();
  const undo = page.getByRole('dialog', { name: 'Undo this sale?' });
  await expect(undo).toBeVisible();
  await doc.capture('undo', 'The Undo this sale window, saying 5 troy oz is added back and $150.00 comes out of Everyday Checking.', {
    focus: undo,
  });
});

test('@doc sell with no account, so no money moves', async ({ page, doc }) => {
  doc.guide('sell-an-asset-or-part-of-a-holding');
  await mockApi(page, { session: 'owner' });
  await page.goto('/assets/ast-0003/entries');
  await page.getByRole('button', { name: 'Sell', exact: true }).click();
  const dialog = page.getByRole('dialog');
  await dialog.getByLabel('How much to sell').fill('5');
  await dialog.getByLabel(/What you got/).fill('100');
  await dialog.getByRole('button', { name: 'Sell', exact: true }).click();
  await expect(page.getByTestId('notice')).toContainText('No money moved.');
  await doc.capture(
    'sold-no-account',
    'The message after a sale with no account chosen: Sold 5 troy oz for $100.00. No money moved, and a loss.',
    { highlight: page.getByTestId('notice') },
  );
});

test('@doc a sale larger than what you hold is refused', async ({ page, doc }) => {
  doc.guide('sell-an-asset-or-part-of-a-holding');
  await mockApi(page, { session: 'owner' });
  await page.goto('/assets/ast-0002/entries');
  await page.getByRole('button', { name: 'Sell', exact: true }).click();
  const dialog = page.getByRole('dialog');
  await dialog.getByLabel('How much to sell').fill('500');
  await dialog.getByLabel(/What you got/).fill('1000');
  await dialog.getByRole('button', { name: 'Sell', exact: true }).click();
  await expect(dialog.getByRole('alert')).toContainText(/420\.12 g short on/);
  await doc.capture('refused', 'The Sell window after a sale that is too large, with a message saying you would be 420.12 g short and on which day.', {
    highlight: dialog.getByRole('alert'),
  });
});

test('@doc add more to a holding', async ({ page, doc }) => {
  doc.guide('sell-an-asset-or-part-of-a-holding');
  await mockApi(page, { session: 'owner' });
  await page.goto('/assets/ast-0003/entries');
  const add = page.getByRole('button', { name: 'Add more' });
  await doc.capture('add-more-button', 'The Add more button beside Sell.', { highlight: add, step: 1 });
  await add.click();
  const dialog = page.getByRole('dialog', { name: 'Add more Silver bars' });
  await dialog.getByLabel('How much to add').fill('2');
  await dialog.getByLabel(/What you paid/).fill('60');
  await dialog.getByLabel('From').selectOption({ label: 'Everyday Checking' });
  await expect(dialog.getByTestId('money-note')).toHaveText("The amount is taken out of this account's balance.");
  await doc.capture(
    'add-more',
    "The Add more Silver bars window: 2 to add, 60 paid, From Everyday Checking, and the note that the amount is taken out of that account's balance.",
    { focus: dialog },
  );
  await dialog.getByRole('button', { name: 'Add', exact: true }).click();
  await expect(page.getByTestId('notice')).toContainText('Added 2 troy oz. $60.00 paid from Everyday Checking.');
  await doc.capture('added', 'The Buy and sell page after adding more: 22 troy oz held, the message Added 2 troy oz and $60.00 paid from Everyday Checking, and the purchase at the top of the History.', {
    fullPage: true,
  });
});

test('@doc set what you paid for something you owned before', async ({ page, doc }) => {
  doc.guide('sell-an-asset-or-part-of-a-holding');
  await mockApi(page, { session: 'owner' });
  await page.goto('/assets/ast-0002/entries');
  const opening = page.locator('ul.rows .row').last();
  await expect(opening).toContainText(/Owned before/);
  await doc.capture('owned-before', 'The History of the gold sovereigns: the last entry reads Owned before, with a Set what you paid button.', {
    highlight: opening.getByRole('button', { name: /Set what you paid/ }),
    step: 1,
  });
  await page.getByRole('button', { name: /Set what you paid/ }).click();
  const dialog = page.getByRole('dialog', { name: 'What you paid' });
  await dialog.getByLabel(/What you paid/).fill('2500');
  await doc.capture('set-paid', 'The What you paid window with 2500 typed in and the note: This records the price only. No money moves.', {
    focus: dialog,
  });
});

test('@doc delete a purchase', async ({ page, doc }) => {
  doc.guide('sell-an-asset-or-part-of-a-holding');
  await mockApi(page, { session: 'owner' });
  await page.goto('/assets/ast-0003/entries');
  await page.getByRole('button', { name: /^Delete\s+Bought 20 troy oz/ }).click();
  const dialog = page.getByRole('dialog', { name: 'Delete this purchase?' });
  await expect(dialog).toBeVisible();
  await doc.capture('delete', 'The Delete this purchase window, saying 20 troy oz is removed and the money goes back into the account.', {
    focus: dialog,
  });
});

test('@doc sell a home whole', async ({ page, doc }) => {
  doc.guide('sell-an-asset-or-part-of-a-holding');
  await mockApi(page, { session: 'owner', withHome: true, withSold: true });
  await page.goto('/assets?tab=property');
  const sell = page.getByRole('button', { name: /^Sell\s+Maple Street house/ });
  await expect(sell).toBeVisible();
  await doc.capture('home-sell-button', 'The Property tab: the Maple Street house with Value history, Sell, Edit and Delete beside it.', {
    highlight: sell,
    step: 1,
  });
  await sell.click();
  const dialog = page.getByRole('dialog', { name: 'Sell Maple Street house' });
  await expect(dialog.getByLabel('How much to sell')).toHaveCount(0);
  await dialog.getByLabel(/What you got/).fill('430000');
  await dialog.getByLabel('Into').selectOption({ label: 'Everyday Checking' });
  await doc.capture('home-sell', 'The Sell Maple Street house window: no weight to enter, What you got 430000, Into Everyday Checking.', {
    focus: dialog,
  });
  await dialog.getByRole('button', { name: 'Sell', exact: true }).click();
  await expect(page.getByTestId('sold-notice')).toContainText('Sold Maple Street house for $430,000.00 into Everyday Checking.');
  const sold = page.locator('section[aria-labelledby="assets-sold-PROPERTY"]');
  await expect(sold).toContainText('Maple Street house');
  await doc.capture('home-sold', 'The Property tab after the sale: the message Sold Maple Street house for $430,000.00 into Everyday Checking, and a Sold list with the house and the flat sold earlier, each with Undo sale.', {
    fullPage: true,
  });
});

test('@doc add a metal holding with what you paid', async ({ page, doc }) => {
  doc.guide('sell-an-asset-or-part-of-a-holding');
  await mockApi(page, { session: 'owner' });
  await page.goto('/assets');
  await page.getByRole('button', { name: 'Add an asset' }).first().click();
  const dialog = page.getByRole('dialog', { name: 'Add an asset' });
  await dialog.getByLabel('What it is').selectOption('PRECIOUS_METAL');
  await dialog.getByLabel('Name').fill('Krugerrands');
  await dialog.getByLabel('Metal').selectOption('GOLD');
  await dialog.getByLabel('Weight').fill('2');
  await dialog.getByLabel('Purity').fill('0.9167');
  await dialog.getByLabel(/What you paid/).fill('3900');
  await dialog.getByLabel('From').selectOption({ label: 'Everyday Checking' });
  await dialog.getByLabel('From').scrollIntoViewIfNeeded();
  await doc.capture('add-asset-paid', "The Add an asset window for gold, with What you paid 3900 and From Everyday Checking, and the note that the amount is taken out of that account's balance.", {
    focus: dialog,
  });
});

test('@doc one open account is chosen for you', async ({ page, doc }) => {
  doc.guide('sell-an-asset-or-part-of-a-holding');
  await mockApi(page, { session: 'owner', oneUsdAccount: true });
  await page.goto('/assets/ast-0003/entries');
  await page.getByRole('button', { name: 'Sell', exact: true }).click();
  const sell = page.getByRole('dialog', { name: 'Sell Silver bars' });
  await expect(sell.getByLabel('Into')).toHaveValue('acc-0001');
  await expect(sell.getByTestId('money-note')).toHaveText("The amount is added to this account's balance.");
  await doc.capture(
    'sell-preselected',
    "The Sell Silver bars window with Into already set to Everyday Checking, the household's only open dollar account, and the note that the amount is added to that account's balance.",
    { focus: sell },
  );
  await sell.getByRole('button', { name: 'Cancel' }).click();

  await page.getByRole('button', { name: 'Add more' }).click();
  const add = page.getByRole('dialog', { name: 'Add more Silver bars' });
  await expect(add.getByLabel('From')).toHaveValue('');
  await add.getByLabel('How much to add').fill('2');
  await add.getByLabel(/What you paid/).fill('60');
  await expect(add.getByLabel('From')).toHaveValue('acc-0001');
  await doc.capture(
    'add-more-preselected',
    "The Add more Silver bars window with 2 to add and 60 paid, and From set to Everyday Checking for you, with the note that the amount is taken out of that account's balance.",
    { focus: add },
  );
});
