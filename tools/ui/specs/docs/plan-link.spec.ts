import { expect, test } from '../../helpers/doc-capture.js';
import { mockApi } from '../../helpers/mock-api.js';
import type { Page } from '@playwright/test';

/**
 * Screens for the guide link-a-transaction-to-a-bill-or-paycheck (#112).
 *
 * Renders against the mocks in tools/ui/helpers/mock-api.ts; no backend (ADR-0013).
 */

test.beforeEach(async ({ page }) => {
  await page.setViewportSize({ width: 1280, height: 720 });
  await mockApi(page, { session: 'owner' });
});

async function recordSpend(page: Page, amount: string, payee: string): Promise<void> {
  await page.goto('/transactions');
  await page.getByRole('button', { name: 'Record a transaction' }).click();
  const dialog = page.getByRole('dialog');
  await dialog.getByLabel('Amount').fill(amount);
  await dialog.getByLabel('Who it was with').fill(payee);
  await dialog.getByRole('button', { name: 'Save' }).click();
  await expect(page.getByRole('dialog')).toHaveCount(0);
}

test('@doc the question after you record a payment', async ({ page, doc }) => {
  doc.guide('link-a-transaction-to-a-bill-or-paycheck');
  await recordSpend(page, '186.00', 'Council');

  const panel = page.getByRole('region', { name: 'Is this a bill?' });
  await expect(panel).toBeVisible();
  await doc.capture(
    'question',
    'The Is this a bill? card after saving a $186.00 payment to Council, with the Council tax bill already picked.',
    { focus: panel, step: 1 },
  );

  await panel.getByLabel('Remember this for Council').check();
  await doc.capture(
    'remember',
    'The same card with Remember this for Council ticked.',
    { highlight: panel.getByLabel('Remember this for Council'), step: 2 },
  );

  await panel.getByRole('button', { name: 'Mark bill paid' }).click();
  await expect(
    page.getByRole('status').filter({ hasText: 'The bill is marked paid' }),
  ).toBeVisible();
  await doc.capture('linked', 'The message Linked. The bill is marked paid. at the top of Transactions, after the card closes.', {
    step: 3,
  });
});

test('@doc nothing picked when no bill fits', async ({ page, doc }) => {
  doc.guide('link-a-transaction-to-a-bill-or-paycheck');
  await recordSpend(page, '12.00', 'Corner Shop');
  const panel = page.getByRole('region', { name: 'Is this a bill?' });
  await expect(panel).toBeVisible();
  await doc.capture(
    'no-match',
    'The Is this a bill? card for a $12.00 payment to Corner Shop: no bill picked, Mark bill paid dimmed, and a Not now button.',
    { focus: panel },
  );
});

test('@doc also record against a debt', async ({ page, doc }) => {
  doc.guide('link-a-transaction-to-a-bill-or-paycheck');
  await recordSpend(page, '342.00', 'Ally Auto');
  const panel = page.getByRole('region', { name: 'Is this a bill?' });
  await panel.getByLabel('Also record this against Car loan').check();
  await doc.capture(
    'debt',
    'The Is this a bill? card for the Car payment bill, with Also record this against Car loan ticked.',
    { focus: panel, highlight: panel.getByLabel('Also record this against Car loan'), step: 2 },
  );
});

test('@doc link money in to a paycheck', async ({ page, doc }) => {
  doc.guide('link-a-transaction-to-a-bill-or-paycheck');
  await page.goto('/transactions');
  const row = page
    .locator('.ledger')
    .getByRole('listitem')
    .filter({ hasText: 'Northwind Systems' });
  await doc.capture(
    'paycheck-button',
    'A Northwind Systems deposit in the ledger with its Link to a paycheck button circled.',
    { highlight: row.getByRole('button', { name: /Link to a paycheck/ }), step: 1 },
  );
  await row.getByRole('button', { name: /Link to a paycheck/ }).click();
  const panel = page.getByRole('region', { name: 'Is this a paycheck you expected?' });
  await expect(panel).toBeVisible();
  await doc.capture(
    'paycheck-question',
    'The Is this a paycheck you expected? card with the Salary paycheck picked and a Mark paycheck received button.',
    { focus: panel, step: 2 },
  );
});

test('@doc a linked row and unlinking', async ({ page, doc }) => {
  doc.guide('link-a-transaction-to-a-bill-or-paycheck');
  await page.goto('/transactions');
  const row = page.locator('.ledger').getByRole('listitem').filter({ hasText: 'Bill: Rent' });
  await doc.capture(
    'linked-row',
    'The Rent transaction in the ledger, showing Bill: Rent.',
    { highlight: row.getByRole('button', { name: /See bill link/ }), step: 1 },
  );
  await row.getByRole('button', { name: /See bill link/ }).click();
  const panel = page.getByRole('region', { name: 'Counted in your plan' });
  await expect(panel).toBeVisible();
  await doc.capture(
    'unlink',
    'The Counted in your plan card saying Counted as the Rent bill, with an Unlink button.',
    { focus: panel, step: 2 },
  );
});

test('@doc use a transaction already recorded on Bills', async ({ page, doc }) => {
  doc.guide('link-a-transaction-to-a-bill-or-paycheck');
  await page.goto('/bills');
  const bill = page
    .getByRole('region', { name: 'Your bills' })
    .getByRole('listitem')
    .filter({ hasText: 'Council tax' })
    .first();
  await bill.getByText('Correct this').first().click();
  await doc.capture(
    'bills-button',
    'The Council tax row opened under Correct this, with Use a transaction already recorded circled.',
    {
      highlight: bill.getByRole('button', { name: 'Use a transaction already recorded' }),
      step: 2,
    },
  );
  await bill.getByRole('button', { name: 'Use a transaction already recorded' }).click();
  const dialog = page.getByRole('dialog');
  await expect(dialog.getByText('Greenfield Market')).toBeVisible();
  await doc.capture(
    'bills-picker',
    'The Use a transaction already recorded window listing nearby payments, such as Greenfield Market and Corner Kitchen.',
    { step: 3 },
  );
});
