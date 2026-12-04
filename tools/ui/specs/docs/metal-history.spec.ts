import { expect, test } from '../../helpers/doc-capture.js';
import { mockApi } from '../../helpers/mock-api.js';

/**
 * Screens for the guide see-your-metals-over-time (#80): the chart per metal, the range switch,
 * the table, the live-prices-off note, and a holding's Bought and sold entries.
 *
 * The history and the entries come from the hand-written `fixtures/metal-history.ts`, a shape
 * fixture: the lines are not the application's arithmetic. The gold sovereigns (79.88 g) are
 * bought 82.88 g and sold 3 g. Adding and deleting are done on screen, against the mock's own
 * entries store, which refuses a sale that would take the holding below zero.
 */

test.beforeEach(async ({ page }) => {
  await page.setViewportSize({ width: 1280, height: 900 });
});

test('@doc metals over time', async ({ page, doc }) => {
  doc.guide('see-your-metals-over-time');
  await mockApi(page, { session: 'owner' });
  await page.goto('/assets');

  const card = page.locator('section[aria-labelledby="metal-history-heading"]');
  await expect(card.getByRole('img', { name: 'Gold value over time' })).toBeVisible();
  await expect(card.locator('app-line-chart polyline')).toHaveCount(2);
  await doc.capture(
    'history',
    'The Metals over time card on the Assets page: a range switch, one chart each for gold and silver with what each is worth now, and a table of the metals and a total.',
    { focus: card },
  );

  const group = card.getByRole('group');
  await card.getByRole('button', { name: '1 year', exact: true }).click();
  await expect(card.getByRole('button', { name: '1 year', exact: true })).toHaveAttribute(
    'aria-pressed',
    'true',
  );
  await doc.capture('range', 'The range switch with 1 year chosen.', { highlight: group, step: 2 });

  await card.getByRole('table').scrollIntoViewIfNeeded();
  await doc.capture('table', 'The table under the charts: each metal, what it is worth now, and the change over the range, with a total.', {
    highlight: card.getByRole('table'),
    step: 3,
  });
});

test('@doc metals over time with live prices off', async ({ page, doc }) => {
  doc.guide('see-your-metals-over-time');
  await mockApi(page, { session: 'owner', metalHistory: 'live-off' });
  await page.goto('/assets');
  const note = page.getByText('Live prices are off, so this uses the daily prices stored.');
  await expect(note).toBeVisible();
  await doc.capture('live-off', 'The note under the charts saying live prices are off, so the charts use the daily prices stored.', {
    highlight: note,
  });
});

test('@doc bought and sold entries', async ({ page, doc }) => {
  doc.guide('see-your-metals-over-time');
  await mockApi(page, { session: 'owner' });
  await page.goto('/assets');

  const link = page.getByRole('link', { name: /Bought and sold\s+Gold sovereigns/ });
  await expect(link).toBeVisible();
  await link.scrollIntoViewIfNeeded();
  await doc.capture('entries-link', 'The Bought and sold link under the gold sovereigns.', {
    highlight: link,
    step: 1,
  });

  await link.click();
  await expect(page.getByRole('heading', { level: 1, name: 'Bought and sold' })).toBeVisible();
  await expect(page.getByTestId('holding-now')).toHaveText('79.88 g');
  await doc.capture(
    'entries',
    'The Bought and sold page for the gold sovereigns: 79.88 g held, a form to add an entry, and the list of entries, a sale of 3 g and a purchase of 82.88 g.',
    { fullPage: true },
  );

  await page.getByLabel('Weight (grams)').fill('5');
  await doc.capture('entries-form', 'The Add an entry form with Bought chosen and a weight of 5 g typed in.', {
    focus: page.locator('section[aria-labelledby="entries-add-heading"]'),
  });
  await page.getByRole('button', { name: 'Add entry' }).click();
  await expect(page.getByText('Added. You now hold 84.88 g.')).toBeVisible();
  await doc.capture('entries-added', 'The confirmation "Added. You now hold 84.88 g." with the new entry at the top of the list.', {
    fullPage: true,
  });

  await page.getByLabel('Sold').check();
  await page.getByLabel('Weight (grams)').fill('500');
  await page.getByRole('button', { name: 'Add entry' }).click();
  const alert = page.getByRole('alert');
  await expect(alert).toContainText(/less than zero on/);
  await doc.capture('entries-refused', 'The message after a sale that is too large: you would hold less than zero on a date, which it names.', {
    highlight: alert,
  });

  await page.getByRole('button', { name: /^Delete\s+Bought 5 g/ }).click();
  const dialog = page.getByRole('dialog', { name: 'Delete this entry?' });
  await expect(dialog).toBeVisible();
  await doc.capture('entries-delete', 'The Delete this entry window asking you to confirm.', {
    focus: dialog,
  });
});

test('@doc a holding with a single Bought entry', async ({ page, doc }) => {
  doc.guide('see-your-metals-over-time');
  await mockApi(page, { session: 'owner' });
  await page.goto('/assets/ast-0003/entries');
  await expect(page.getByRole('heading', { level: 1, name: 'Bought and sold' })).toBeVisible();
  const list = page.locator('section[aria-labelledby="entries-list-heading"]');
  await expect(list.locator('li.row')).toHaveCount(1);
  await doc.capture(
    'entries-single',
    'The Entries list for the silver bars: a single Bought entry.',
    { focus: list },
  );
});
