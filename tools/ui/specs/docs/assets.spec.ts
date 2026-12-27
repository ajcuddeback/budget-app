import { expect, test } from '../../helpers/doc-capture.js';
import { mockApi } from '../../helpers/mock-api.js';
import type { Page } from '@playwright/test';
import { openOptionalFeatures } from '../../helpers/nav.js';

/**
 * Screens for the assets guides: track-what-you-own, see-your-net-worth and
 * turn-on-live-metal-prices.
 *
 * Every figure comes out of the GENERATED asset fixtures (`asset-api.generated.ts`), so these
 * captures show the real application's arithmetic: the Subaru at $16,500.00 with $5,850.00 of
 * equity against the car loan, the gold sovereigns at the stored spot price, and a net worth of
 * $8,585.12 with Berlin Savings left out because it is in euros. The dialogs are captured filled
 * in and never sent: the mock answers no asset write.
 */

test.beforeEach(async ({ page }) => {
  await page.setViewportSize({ width: 1280, height: 720 });
});

const card = (page: Page, heading: string) =>
  page.locator(`section.card[aria-labelledby="${heading}"]`);

test('@doc the Assets page and adding an asset', async ({ page, doc }) => {
  doc.guide('track-what-you-own');
  await mockApi(page, { session: 'owner', withHome: true });

  await page.goto('/home');
  await page.getByRole('link', { name: 'Accounts', exact: true }).first().click();
  const link = page
    .getByRole('navigation', { name: 'Accounts pages' })
    .getByRole('link', { name: 'Things you own' });
  await expect(link).toBeVisible();
  await doc.capture('assets-link', 'The Things you own tab of Accounts.', {
    highlight: link,
    step: 1,
  });

  await link.click();
  await expect(page.getByRole('heading', { name: 'Assets', level: 1 })).toBeVisible();
  await expect(page.getByRole('tab')).toHaveText(['Metals', 'Property', 'Vehicles', 'Other']);
  await doc.capture(
    'list',
    'The Assets page opening on the Metals tab: a tab for each kind you hold, the total for that kind, Metals over time, and one row each for gold and silver.',
    { fullPage: true },
  );

  await page.getByRole('tab', { name: 'Vehicles' }).click();
  await expect(page.getByText(/Equity \$5,850\.00/)).toBeVisible();
  await doc.capture(
    'vehicles',
    'The Vehicles tab: the total, Value over time, and the Subaru Outback with its equity against the car loan and Value history, Sell, Edit and Delete beside it.',
    { fullPage: true },
  );

  const add = page.getByRole('button', { name: 'Add an asset' }).first();
  await doc.capture('add-button', 'The Add an asset button at the top of the Assets page.', {
    highlight: add,
    step: 2,
  });

  await add.click();
  const dialog = page.getByRole('dialog', { name: 'Add an asset' });
  await expect(dialog).toBeVisible();
  await dialog.getByLabel('What it is').selectOption('PROPERTY');
  await dialog.getByLabel('Name').fill('Our home');
  await dialog.getByLabel('Value', { exact: true }).fill('410000');
  await doc.capture(
    'add-dialog',
    'The Add an asset window filled in for a home: what it is, its name, a value of 410000 and the date that value is from, with a choice of the loan it secures.',
    { focus: dialog },
  );

  await dialog.getByLabel('What it is').selectOption('PRECIOUS_METAL');
  await dialog.getByLabel('Name').fill('Krugerrands');
  await dialog.getByLabel('Metal').selectOption('GOLD');
  await dialog.getByLabel('Weight').fill('2');
  await dialog.getByLabel('Purity').fill('0.9167');
  await dialog.getByLabel('The live spot price').check();
  await expect(dialog.getByLabel('Value', { exact: true })).toHaveCount(0);
  // Checking the radio scrolled the window's body; the metal's fields are the point here.
  await dialog.getByLabel('What it is').scrollIntoViewIfNeeded();
  await doc.capture(
    'add-metal',
    'The Add an asset window filled in for two troy ounces of 22 carat gold, valued at the live spot price, so it asks for no value of its own.',
    { focus: dialog },
  );
  await page.keyboard.press('Escape');

  await page.goto('/debt-plan/deb-0002?tab=overview');
  const equity = page.getByText(/Subaru Outback equity \$5,850\.00/);
  await expect(equity).toBeVisible();
  await doc.capture(
    'debt-equity',
    'The car loan’s page, with the line under its balance saying the Subaru Outback’s equity, its value and what the loan owes.',
    { highlight: equity },
  );
});

test('@doc net worth and its parts', async ({ page, doc }) => {
  doc.guide('see-your-net-worth');
  await mockApi(page, { session: 'owner' });

  await page.goto('/home');
  const home = card(page, 'home-net-worth-heading');
  await expect(home).toBeVisible();
  await doc.capture(
    'home-card',
    'The Net worth card on Home: $8,585.12, with assets, accounts and debts underneath and a small line of the past year.',
    { focus: home },
  );

  await page.goto('/net-worth');
  await expect(page.getByRole('heading', { name: 'Net worth', level: 1 })).toBeVisible();
  await expect(page.locator('p.headline')).toContainText('$8,585.12');
  await doc.capture(
    'page',
    'The Net worth page: net worth today with assets, accounts and debts, assets by kind, the Berlin Savings account not in the total, and net worth over time.',
    { fullPage: true },
  );

  await doc.capture(
    'not-in-total',
    'The Not in this total card listing Berlin Savings in euros.',
    { focus: card(page, 'net-worth-other-heading') },
  );

  await expect(page.getByRole('heading', { name: 'Net worth over time' })).toBeVisible();
  await doc.capture(
    'trend',
    'Net worth over time: the 3 months, 1 year and All switch, a daily line, the sentence saying when the history starts, and a table of month-end figures.',
    { focus: card(page, 'net-worth-trend-heading') },
  );
});

test('@doc net worth history below zero', async ({ page, doc }) => {
  doc.guide('see-your-net-worth');
  await mockApi(page, { session: 'owner', netWorthHistory: 'below-zero' });

  await page.goto('/net-worth');
  await expect(page.getByRole('heading', { name: 'Net worth over time' })).toBeVisible();
  await expect(page.locator('.chart-zero')).toHaveCount(1);
  await doc.capture(
    'below-zero',
    'Net worth over time when the history crosses zero: a dashed line labelled $0.00 separates the months below it from the months above it.',
    { focus: card(page, 'net-worth-trend-heading') },
  );
});

test('@doc the administrator turns on live metal prices', async ({ page, doc }) => {
  doc.guide('turn-on-live-metal-prices');
  await mockApi(page, { session: 'owner' });

  await page.goto('/admin');
  await openOptionalFeatures(page);
  const section = page.locator('section[aria-labelledby="admin-metal-prices-heading"]');
  await expect(section).toBeVisible();
  await doc.capture(
    'off',
    'The Live metal prices part of Admin, switched off, saying exactly what the server would send and to which address.',
    { focus: section },
  );

  await section.getByRole('button', { name: 'Turn on live metal prices' }).click();
  await expect(page.getByText(/Live metal prices are on\./).first()).toBeVisible();
  await doc.capture(
    'on',
    'Live metal prices switched on, with the confirmation and a button to turn them off again.',
    { focus: section },
  );
});
