import { expect, test } from '../../helpers/doc-capture.js';
import { mockApi } from '../../helpers/mock-api.js';
import { mockBank } from '../../helpers/mock-bank.js';
import { openOptionalFeatures } from '../../helpers/nav.js';

/**
 * Screens for the guides track-your-investments, turn-on-investment-prices and the investment part
 * of link-your-bank-accounts (#99). Every figure on the holdings page is from
 * `investment-api.generated.ts`, which `DemoFixtureIT` generates from the real application.
 */

test.beforeEach(async ({ page }) => {
  await page.setViewportSize({ width: 1280, height: 900 });
  await page.clock.setFixedTime(new Date('2026-08-20T12:00:00Z'));
});

test('@doc an investment and its holdings', async ({ page, doc }) => {
  doc.guide('track-your-investments');
  await mockApi(page, { session: 'owner', investments: true });

  await page.goto('/assets');
  const row = page.getByRole('heading', { name: 'Retirement brokerage' });
  await expect(row).toBeVisible();
  await doc.capture(
    'tab',
    'The Investments group on Things you own: Retirement brokerage’s card, whose name opens its holdings.',
    { highlight: page.getByRole('link', { name: 'Retirement brokerage', exact: true }) },
  );

  await page.getByRole('button', { name: 'Add something' }).click();
  const dialog = page.getByRole('dialog');
  await dialog.getByLabel('What it is').selectOption('INVESTMENT');
  await dialog.getByLabel('Name').fill('Retirement brokerage');
  await expect(dialog.getByLabel('From what it holds')).toBeChecked();
  await doc.capture(
    'new',
    'Add an asset with What it is set to Investments, the name Retirement brokerage, and Value it at set to From what it holds.',
    { focus: dialog },
  );
  await page.keyboard.press('Escape');

  await page.goto('/assets/ast-0010/holdings');
  await expect(page.getByTestId('invest-value')).toHaveText('$19,680.36');
  const value = page.locator('section[aria-labelledby="invest-value-heading"]');
  const byType = page.locator('section[aria-labelledby="invest-allocation-heading"]');
  await doc.capture(
    'value',
    'The value of Retirement brokerage: $19,680.36, from what it holds, with a note to type a price for each holding or ask your administrator about prices.',
    { focus: value },
  );
  await byType.scrollIntoViewIfNeeded();
  await doc.capture(
    'by-type',
    'By type: Stock 14% $2,694.36, Bond 22% $4,329.00, Fund 58% $11,407.00 and Cash 6% $1,250.00.',
    { focus: byType },
  );

  const held = page.locator('section[aria-labelledby="invest-holdings-heading"]');
  await held.scrollIntoViewIfNeeded();
  await doc.capture(
    'holdings',
    'What it holds: AAPL, BND and VTI, each with its shares, its price, where the price came from and when, its value and its change over a month, then the cash line.',
    { focus: held },
  );

  await held.getByRole('button', { name: /Details VTI/ }).click();
  const detail = held.locator('#holding-detail-pos-0001');
  await expect(detail.getByText('Owned before Mar 2, 2026', { exact: true })).toBeVisible();
  await doc.capture(
    'details',
    'VTI opened: Bought 2.5 with its date, and Owned before Mar 2, 2026 with 40 shares, then boxes to add a Bought or Sold entry, set a price and change its type.',
    { focus: detail },
  );

  const add = page.locator('section[aria-labelledby="invest-add-heading"]');
  await add.getByLabel('Ticker or fund code').fill('VXUS');
  await add.getByLabel('Name, optional').fill('Vanguard Total International');
  await add.getByLabel('Shares or units').fill('30');
  await add.scrollIntoViewIfNeeded();
  await doc.capture(
    'add',
    'Add a holding, filled in: type Fund, ticker VXUS, a name, 30 shares and the date held since, with Add holding below.',
    { focus: add, highlight: add.getByRole('button', { name: 'Add holding' }) },
  );
});

test('@doc an investment the bank values', async ({ page, doc }) => {
  doc.guide('track-your-investments');
  await mockApi(page, { session: 'owner', investments: 'bank' });
  await page.goto('/assets/ast-0010/holdings');
  const note = page.getByTestId('bank-note');
  await expect(note).toBeVisible();
  const lines = page.getByTestId('invest-source');
  await expect(lines.first()).toHaveText("Your bank's latest figure is from Aug 19, 2026");
  await expect(lines.nth(1)).toContainText('Checked with your bank today at');
  await doc.capture(
    'bank',
    'The value of an investment the bank sets: the day of the bank’s latest figure, when Nightjar Budget last checked with the bank, and a note that the bank sets this value on every sync.',
    {
      focus: page.locator('section[aria-labelledby="invest-value-heading"]'),
      highlight: lines.nth(1),
    },
  );
});

test('@doc the administrator turns on investment prices', async ({ page, doc }) => {
  doc.guide('turn-on-investment-prices');
  await mockApi(page, { session: 'owner' });

  await page.goto('/admin');
  await openOptionalFeatures(page);
  const section = page.locator('section[aria-labelledby="admin-security-prices-heading"]');
  await expect(section).toBeVisible();
  await doc.capture(
    'off',
    'The Investment prices part of Admin, switched off, saying exactly what the server would send and to which address.',
    { focus: section },
  );

  await section.getByRole('button', { name: 'Turn on investment prices' }).click();
  await expect(page.getByText(/Investment prices are on\./).first()).toBeVisible();
  await doc.capture(
    'on',
    'Investment prices switched on, with the confirmation and a button to turn them off again.',
    { focus: section },
  );
});

test('@doc a brokerage tracked as an investment', async ({ page, doc }) => {
  doc.guide('link-your-bank-accounts');
  await mockApi(page, { session: 'owner', balanceCorrection: 'demo', investments: 'bank' });
  await mockBank(page, { investments: true });

  await page.goto('/bank-connections/bcn-1/accounts');
  const card = page.locator('app-bank-link-card').filter({ hasText: 'Brokerage (2231)' });
  await card.getByLabel('Use it as').selectOption('INVEST');
  await card.getByLabel('Investment', { exact: true }).selectOption('ast-0010');
  await doc.capture(
    'invest',
    'Brokerage (2231) with Use it as set to An investment, Retirement brokerage chosen, and the note that no transactions sync.',
    { focus: card },
  );

  await page.goto('/bank-connections');
  const tracked = page.getByRole('listitem').filter({ hasText: 'Retirement brokerage' });
  await expect(tracked.getByRole('button', { name: /^Stop tracking/ })).toBeVisible();
  await doc.capture(
    'invested',
    'Retirement brokerage among the connection’s accounts: Linked · value only, a Linked chip, and a Stop tracking button.',
    { highlight: tracked },
  );
});
