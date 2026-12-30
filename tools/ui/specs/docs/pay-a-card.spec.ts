import type { Page } from '@playwright/test';
import { expect, test } from '../../helpers/doc-capture.js';
import { mockApi } from '../../helpers/mock-api.js';

/**
 * Screens for pay-a-card. The mock's `payACard: 'demo'` option (fixtures/pay-a-card.ts) gives the
 * Travel Card a minimum, a due date and a lump-sum payment, adds the Citi Gold, links the Visa to
 * the Travel Card and paints a bill as paid by a card payment. The frozen day is 20 August 2026.
 */

const FROZEN = new Date('2026-08-20T12:00:00Z');

async function open(page: Page, path: string, session: 'owner' | 'viewer' = 'owner'): Promise<void> {
  await page.setViewportSize({ width: 1280, height: 720 });
  await mockApi(page, { session, payACard: 'demo' });
  await page.clock.setFixedTime(FROZEN);
  await page.goto(path);
}

const dialog = (page: Page) => page.getByRole('dialog');

test('@doc pay a card from Transactions', async ({ page, doc }) => {
  doc.guide('pay-a-card');
  await open(page, '/transactions');
  await doc.capture('button', 'The top of Transactions with Pay a card beside Move money.', {
    highlight: page.getByRole('button', { name: 'Pay a card' }),
    step: 1,
  });

  await page.getByRole('button', { name: 'Pay a card' }).click();
  await dialog(page).getByLabel('Paid from').selectOption({ label: 'Everyday Checking' });
  await doc.capture(
    'sheet',
    'The Pay a card window for the Travel Card: Paid from Everyday Checking, Date, and an amount with Balance, Minimum and Other amount.',
    { highlight: dialog(page).getByLabel('Minimum'), step: 2 },
  );

  await dialog(page).getByRole('button', { name: 'Add another card' }).click();
  await expect(dialog(page)).toContainText('Total: $568.44');
  await doc.capture(
    'lump-sum',
    'The Pay a card window with two cards, Travel Card and Citi Gold, and a total of $568.44.',
    { highlight: dialog(page).getByRole('group', { name: 'Card 2' }), step: 3 },
  );

  await dialog(page).getByRole('button', { name: 'Record payment' }).click();
  const toast = page.getByRole('status').filter({ hasText: 'Paid 2 cards' });
  await expect(toast).toBeVisible();
  await doc.capture(
    'toast',
    'The message after paying two cards, saying what else happened for each.',
    { highlight: toast, step: 4 },
  );
});

test('@doc the card page figures', async ({ page, doc }) => {
  doc.guide('pay-a-card');
  await open(page, '/accounts/acc-0003/card');
  const figures = page.getByRole('region', { name: 'What this card owes' });
  await expect(figures).toContainText('Paid this month');
  await doc.capture(
    'card-page',
    'The Travel Card page: Paid this month, Paid last month, Minimum payment and Next due.',
    { highlight: figures, step: 1 },
  );
  const part = page.getByText('Part of a lump sum');
  await expect(part).toHaveCount(1);
  await doc.capture(
    'lump-sum-payment',
    'The Travel Card payments list with one payment marked Part of a lump sum, and its Undo button.',
    { highlight: part, step: 2 },
  );
});

test('@doc what a card payment does to a debt and a bill', async ({ page, doc }) => {
  doc.guide('pay-a-card');
  await open(page, '/debt-plan/deb-0001?tab=payments');
  const history = page.getByRole('region', { name: 'Payment history' });
  const from = history.locator('text=From a card payment · Everyday Checking >> visible=true').first();
  await expect(from).toBeVisible();
  await doc.capture(
    'debt-payment',
    "The Visa's payment history with a payment marked From a card payment.",
    { highlight: from, step: 1 },
  );

  await page.goto('/bills');
  const row = page
    .getByRole('region', { name: 'Paid', exact: true })
    .getByRole('listitem')
    .filter({ hasText: 'Paid by a card payment' });
  await expect(row).toHaveCount(1);
  await doc.capture('bill-row', 'The Travel Card payment under Paid: Paid by a card payment · Aug 18, 2026, Paid, $200.00. It is circled.', {
    highlight: row,
    step: 1,
  });
});

test('@doc the check-in asks Did you pay', async ({ page, doc }) => {
  doc.guide('pay-a-card');
  await open(page, '/check-in');
  const ask = page.locator('section', { hasText: 'Did you pay Travel Card?' }).last();
  await expect(ask).toBeVisible();
  await doc.capture(
    'check-in',
    'The check-in asking Did you pay Travel Card?, with Pay it now and Not yet.',
    { highlight: ask, step: 1 },
  );
});

test('@doc a viewer and Pay a card', async ({ page, doc }) => {
  doc.guide('pay-a-card');
  await open(page, '/transactions', 'viewer');
  await expect(page.getByRole('heading', { name: 'Transactions' }).first()).toBeVisible();
  await expect(page.getByRole('button', { name: 'Pay a card' })).toHaveCount(0);
  await doc.capture('viewer', 'Transactions as a viewer sees it: no Pay a card or Move money button.');
});
