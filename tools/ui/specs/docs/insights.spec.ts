import type { Page } from '@playwright/test';
import { expect, test } from '../../helpers/doc-capture.js';
import { mockApi } from '../../helpers/mock-api.js';

/**
 * Screens for the slice 13 guide: see-where-your-money-went.
 *
 * Every figure comes from the GENERATED report fixtures (`DemoFixtureIT`): the real application's
 * sums over the demo household's twelve months, with the browser's clock at the demo instant, 20
 * August 2026, because the page builds its ranges from the device's own date.
 */

const DEMO_NOW = new Date('2026-08-20T12:00:00Z');

const chartCard = (page: Page) => page.locator('section[aria-labelledby="insights-chart-heading"]');
const whereCard = (page: Page) => page.locator('section[aria-labelledby="insights-where-heading"]');

async function open(page: Page): Promise<void> {
  await page.clock.setFixedTime(DEMO_NOW);
  await page.goto('/insights');
  await expect(page.getByRole('heading', { name: 'Insights', level: 1 })).toBeVisible();
}

test.beforeEach(async ({ page }) => {
  await page.setViewportSize({ width: 1280, height: 720 });
  await mockApi(page, { session: 'owner' });
});

test('@doc insights, end to end', async ({ page, doc }) => {
  doc.guide('see-where-your-money-went');
  await open(page);

  await doc.capture(
    'page',
    'The Insights page: the 6 months and 12 months buttons, two figures at the top, the Coming in and going out card, then the Where August went and Compared with June cards side by side.',
    { fullPage: true },
  );

  await doc.capture(
    'income',
    'The Coming in and going out card: a pair of bars for each month from Sep 2025 to Aug 2026, money coming in and money going out, with August striped and the line saying August isn’t finished yet.',
    { focus: chartCard(page) },
  );

  await doc.capture('range', 'The 6 months and 12 months buttons, with 12 months selected.', {
    highlight: page.getByRole('group', { name: 'Range' }),
    step: 1,
  });

  await page.getByText('Show as a table').click();
  await doc.capture(
    'figures',
    'Show as a table opened: a table with one row per month, from September 2025 to August 2026 (so far), giving income, spending, needs a category in and out, and kept.',
    { focus: chartCard(page) },
  );
});

test('@doc where a month went', async ({ page, doc }) => {
  doc.guide('see-where-your-money-went');
  await open(page);

  await doc.capture(
    'where',
    'The Where August went card: a row for each category with its share of the spending, its amount and a bar, and a line saying $92.15 needs a category.',
    { focus: whereCard(page) },
  );

  await page.getByRole('button', { name: "Show what's in Bills" }).click();
  await doc.capture(
    'children',
    'Bills opened to show Rent at $1,450.00 and Utilities at $101.30.',
    { highlight: page.getByRole('button', { name: "Hide what's in Bills" }), step: 2 },
  );
});

test('@doc insights with nothing recorded', async ({ page, doc }) => {
  doc.guide('see-where-your-money-went');
  await page.unrouteAll({ behavior: 'ignoreErrors' });
  await mockApi(page, { session: 'owner', reports: 'empty' });
  await open(page);

  await doc.capture(
    'empty',
    'The Insights page saying Nothing to show yet. Insights fill in after a month.',
    { focus: page.getByTestId('insights-empty') },
  );
});

test('@doc insights with two currencies', async ({ page, doc }) => {
  doc.guide('see-where-your-money-went');
  await page.unrouteAll({ behavior: 'ignoreErrors' });
  await mockApi(page, { session: 'owner', reports: 'two-currencies' });
  await open(page);

  await doc.capture(
    'currency',
    'The Currency buttons, USD and EUR, above the cards, with the note that each currency is reported on its own.',
    { highlight: page.getByRole('group', { name: 'Currency' }), step: 1 },
  );
});
