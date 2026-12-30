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
  const sentence = page.getByRole('heading', { level: 1, name: '$25.90 left for August' });
  await expect(sentence).toBeVisible();
  await expect(card(page, 'Goals and debt')).toBeVisible();

  await doc.capture(
    'page',
    'Home for August 2026: $25.90 left for August over the month bar, the Weekly check-in line, then Needs you beside Goals and debt, Coming up across the page, and Envelopes, Spending by category and Accounts.',
    { fullPage: true },
  );

  await doc.capture(
    'whats-left',
    'The card at the top of Home: $25.90 left for August, Coming in $3,640.00, Planned out $3,614.10 and Bills to pay $608.00 of $2,301.10, over a bar split into Bills, Envelopes, Debt payments and Goals.',
    { focus: page.locator('app-hero').first() },
  );

  await doc.capture(
    'spending',
    'The Spending by category card: $1,872.65 spent so far in August 2026 and $1,943.10 in all in July 2026, then bars for Bills $1,548.30, Groceries $191.15, Transport $92.00 and Eating Out $41.20, and a link saying $92.15 needs a category.',
    { focus: card(page, 'Spending by category') },
  );

  await doc.capture(
    'coming-up',
    'The Coming up card: a two-week timeline, Council tax overdue at the start, then Weekend work and Salary coming in above the line and Cleaner going out below it.',
    { focus: card(page, 'Coming up') },
  );

  await doc.capture(
    'envelopes',
    'The Envelopes card: four bars of what is left, Eating Out over by $11.20, Groceries $116.70 left of $400.00, Fuel $58.00 left of $120.00 and Adhoc $150.00 left of $150.00.',
    { focus: card(page, 'Envelopes') },
  );
});
