import type { Page } from '@playwright/test';
import { expect, test } from '../../helpers/doc-capture.js';
import { mockApi } from '../../helpers/mock-api.js';

/**
 * Screens for pay-a-card's "Count it toward a planned extra" (#172). With `cardExtras: 'demo'`
 * (fixtures/card-extras.ts) the Travel Card pays down the Visa, which has $300.00 of August's
 * planned extra still to pay, and its 18 August payment is asked about in Needs you. The frozen day
 * is 20 August 2026.
 */

const FROZEN = new Date('2026-08-20T12:00:00Z');

async function open(page: Page, path: string): Promise<void> {
  await page.setViewportSize({ width: 1280, height: 720 });
  await mockApi(page, {
    session: 'owner',
    payACard: 'demo',
    plannedExtras: 'demo',
    billMatches: 'demo',
    cardExtras: 'demo',
  });
  await page.clock.setFixedTime(FROZEN);
  await page.goto(path);
}

test('@doc pay a card toward a planned extra', async ({ page, doc }) => {
  doc.guide('pay-a-card');
  await open(page, '/transactions');
  await page.getByRole('button', { name: 'Pay a card' }).click();
  const dialog = page.getByRole('dialog');
  const toggle = dialog.getByLabel("Counts toward August 2026's planned extra");
  await toggle.check();
  await expect(dialog.getByLabel('How much of this payment counts toward it')).toHaveValue('300');
  await doc.capture(
    'planned-extra',
    "The Pay a card window for the Travel Card with Counts toward August 2026's planned extra ticked, a note that $300.00 of the $500.00 planned is unpaid, and How much of this payment counts toward it set to 300.",
    { highlight: toggle, step: 1 },
  );
});

test('@doc needs you asks about a card payment', async ({ page, doc }) => {
  doc.guide('pay-a-card');
  await open(page, '/bank-connections/questions');
  const item = page
    .getByRole('listitem')
    .filter({ hasText: "Count the extra $165.00 toward August 2026's planned extra?" });
  await expect(item).toBeVisible();
  await doc.capture(
    'needs-you-extra',
    "Needs you asking Count the extra $165.00 toward August 2026's planned extra? about a $200.00 Travel Card payment from Everyday Checking on Aug 18, 2026, with Yes, count it and No.",
    { highlight: item, step: 1 },
  );

  await item.getByRole('button', { name: 'Yes, count it' }).click();
  await expect(item).toHaveCount(0);
  await page.goto('/accounts/acc-0003/card');
  const stop = page.getByRole('button', { name: /Stop counting the .* payment/ });
  await expect(stop).toBeVisible();
  await doc.capture(
    'stop-counting',
    "The Travel Card's Recent payments: the $200.00 payment says $165.00 counts toward August 2026's planned extra and A planning figure: no money moves, with Stop counting this and Undo.",
    { highlight: stop, step: 2 },
  );
});
