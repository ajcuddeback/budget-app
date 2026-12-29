import { expect, test } from '../../helpers/doc-capture.js';
import { mockApi } from '../../helpers/mock-api.js';

/**
 * Screens for the guide see-your-metals-over-time (#80, #100, #101): the Metals tab, with Metals over
 * time first, one chart per metal in its own colour, the range switch, the table, the live-prices-off
 * note, and each metal folded into one row.
 *
 * The history comes from the hand-written `fixtures/metal-history.ts`, a shape fixture: the lines
 * are not the application's arithmetic. Selling and adding more to a holding is the other guide,
 * `sell-an-asset-or-part-of-a-holding` (`assets-sell.spec.ts`).
 */

test.beforeEach(async ({ page }) => {
  await page.setViewportSize({ width: 1280, height: 900 });
});

test('@doc metals over time', async ({ page, doc }) => {
  doc.guide('see-your-metals-over-time');
  await mockApi(page, { session: 'owner' });
  await page.goto('/assets');
  await expect(page.getByRole('heading', { name: 'Precious metals' })).toBeVisible();

  const card = page.locator('section[aria-labelledby="metal-history-heading"]');
  await expect(card.getByRole('img', { name: 'Gold value over time' })).toBeVisible();
  await expect(card.locator('app-line-chart polyline')).toHaveCount(2);
  await doc.capture(
    'history',
    'The Metals over time card under Precious metals on Things you own: a range switch, one chart each for gold and silver in its own colour with what each is worth now, and a table of the metals and a total.',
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

test('@doc the Precious metals group: a card for each holding', async ({ page, doc }) => {
  doc.guide('see-your-metals-over-time');
  await mockApi(page, { session: 'owner' });
  await page.goto('/assets');
  const group = page.locator('section.group', { hasText: 'Precious metals' });
  await expect(group.getByRole('link', { name: 'Gold sovereigns', exact: true })).toBeVisible();
  await doc.capture(
    'tab',
    'The Precious metals group on Things you own: its heading with 2 things and their value, then a card for the gold sovereigns and one for the silver bars, each with its weight, Live price and value.',
    { focus: group },
  );
});
