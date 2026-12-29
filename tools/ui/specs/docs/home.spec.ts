import { expect, test } from '../../helpers/doc-capture.js';
import { mockApi } from '../../helpers/mock-api.js';
import type { Page } from '@playwright/test';

/**
 * Screens for the guide see-how-your-month-is-going: Home.
 *
 * The browser's clock is the demo instant, 20 August 2026. Home names the device's month and
 * reads that month's figures, so a pinned clock is what makes the capture the same every run.
 */

test.beforeEach(async ({ page }) => {
  await page.setViewportSize({ width: 1280, height: 720 });
  await page.clock.setFixedTime(new Date('2026-08-20T12:00:00Z'));
});

const card = (page: Page, name: string) => page.getByRole('region', { name, exact: true });

test('@doc Home, and what each card shows', async ({ page, doc }) => {
  doc.guide('see-how-your-month-is-going');
  // After the doc fixture's own mock, so this one answers: it knows the pinned day.
  await mockApi(page, { session: 'owner', today: '2026-08-20' });

  await page.goto('/');
  await expect(page).toHaveURL(/\/home$/);
  const sentence = page.getByRole('heading', { level: 1, name: /covered for August/ });
  await expect(sentence).toBeVisible();
  await expect(card(page, 'Goals and debt')).toBeVisible();

  await doc.capture(
    'page',
    'Home for August 2026: the sentence You’re covered for August, with $25.90 still free, the Weekly check-in line, then Needs you, Coming up, Envelopes and Spending by category on the left, and Goals and debt and Accounts on the right.',
    { fullPage: true },
  );

  await doc.capture(
    'whats-left',
    'The card at the top of Home: You’re covered for August, with $25.90 still free, then Coming in $3,640.00, Planned out $3,614.10 and Bills still to pay $608.00 of $2,301.10.',
    { focus: page.locator('app-hero').first() },
  );

  await doc.capture(
    'spending',
    'The Spending by category card: $1,872.65 spent so far in August 2026 and $1,943.10 in all in July 2026, then bars for Bills $1,548.30, Groceries $191.15, Transport $92.00 and Eating Out $41.20, and a link saying $92.15 needs a category.',
    { focus: card(page, 'Spending by category') },
  );

  await doc.capture(
    'coming-up',
    'The Coming up card: Council tax, overdue since Aug 10, 2026, then Cleaner tomorrow and in 8 days.',
    { focus: card(page, 'Coming up') },
  );

  await doc.capture(
    'envelopes',
    'The Envelopes card: four jars, Eating Out over by $11.20, Groceries $116.70 left, Fuel $58.00 left and Adhoc $150.00 left, with All 4.',
    { focus: card(page, 'Envelopes') },
  );
});
