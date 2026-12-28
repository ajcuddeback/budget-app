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

async function openForm(page: Page, amount: string, payee: string) {
  await page.goto('/transactions');
  await page.getByRole('button', { name: 'Record a transaction' }).click();
  const dialog = page.getByRole('dialog');
  await dialog.getByLabel('Amount').fill(amount);
  await dialog.getByLabel('Who it was with').fill(payee);
  // The bill list loads once the amount and payee are in.
  await expect(dialog.getByLabel('Pays a bill')).toBeVisible();
  return dialog;
}

test('@doc Pays a bill on the transaction form', async ({ page, doc }) => {
  doc.guide('link-a-transaction-to-a-bill-or-paycheck');
  const dialog = await openForm(page, '186.00', 'Council');
  await expect(dialog.getByText('Suggested: the name matches')).toBeVisible();
  await doc.capture(
    'pays-a-bill',
    'The Record a transaction window with 186.00 and Council filled in: Pays a bill already set to Council tax, with Suggested: the name matches under it.',
    { highlight: dialog.getByLabel('Pays a bill'), step: 1 },
  );

  await expect(dialog.getByLabel('Remember this for Council')).toBeVisible();
  await doc.capture(
    'bill-chosen',
    'The same window with Council tax chosen in Pays a bill, and a Remember this for Council box under it.',
    { highlight: dialog.getByLabel('Pays a bill'), step: 2 },
  );

  await dialog.getByLabel('Remember this for Council').check();
  await dialog.getByRole('button', { name: 'Save' }).click();
  await expect(page.getByRole('dialog')).toHaveCount(0);
  await expect(page.getByText('Transaction recorded and linked.')).toBeVisible();
  await doc.capture(
    'linked',
    'The message Transaction recorded and linked. at the top of Transactions, after the window closes.',
    { step: 5 },
  );
});

test('@doc nothing suggested when no bill fits', async ({ page, doc }) => {
  doc.guide('link-a-transaction-to-a-bill-or-paycheck');
  const dialog = await openForm(page, '12.00', 'Corner Shop');
  await doc.capture(
    'no-match',
    'The Record a transaction window for 12.00 to Corner Shop: Pays a bill is set to Not linked, with no suggestion under it.',
    { highlight: dialog.getByLabel('Pays a bill') },
  );
});

test('@doc nothing due near the date', async ({ page, doc }) => {
  doc.guide('link-a-transaction-to-a-bill-or-paycheck');
  await page.route(/\/api\/plan-candidates/, (route) =>
    route.fulfill({
      json: {
        transactionId: null,
        currency: 'USD',
        kind: 'BILL',
        reason: null,
        bills: [],
        income: [],
        truncated: false,
      },
    }),
  );
  await page.goto('/transactions');
  await page.getByRole('button', { name: 'Record a transaction' }).click();
  const dialog = page.getByRole('dialog');
  await dialog.getByLabel('Amount').fill('12.00');
  await dialog.getByLabel('Who it was with').fill('Corner Shop');
  await expect(dialog.getByLabel('Pays a bill')).toBeDisabled();
  await expect(dialog.getByLabel('Pays a bill')).toContainText('No bills due within a week of this date');
  await doc.capture(
    'none-near',
    'The Record a transaction window with the Pays a bill list dimmed and reading No bills due within a week of this date, and You can also link it later from the transaction underneath.',
    { highlight: dialog.getByLabel('Pays a bill') },
  );
});

test('@doc also record against a debt', async ({ page, doc }) => {
  doc.guide('link-a-transaction-to-a-bill-or-paycheck');
  const dialog = await openForm(page, '342.00', 'Ally Auto');
  await expect(dialog.getByText('Suggested: you linked this payee before')).toBeVisible();
  await dialog.getByLabel('Also record this against Car loan').check();
  await doc.capture(
    'debt',
    'The Record a transaction window with Car payment chosen in Pays a bill and Also record this against Car loan ticked.',
    { highlight: dialog.getByLabel('Also record this against Car loan'), step: 4 },
  );
});

test('@doc money in offers a paycheck', async ({ page, doc }) => {
  doc.guide('link-a-transaction-to-a-bill-or-paycheck');
  await page.goto('/transactions');
  await page.getByRole('button', { name: 'Record a transaction' }).click();
  const dialog = page.getByRole('dialog');
  await dialog.getByRole('radio', { name: 'Money in' }).check();
  await dialog.getByLabel('Amount').fill('3200.00');
  await dialog.getByLabel('Who it was with').fill('Northwind Systems');
  await expect(dialog.getByText('Suggested: the name matches')).toBeVisible();
  await doc.capture(
    'paycheck-field',
    'The Record a transaction window with Money in chosen: the field is called Paycheck, already set to Salary, with Suggested: the name matches under it.',
    { highlight: dialog.getByLabel('Paycheck'), step: 1 },
  );
});

test('@doc already recorded', async ({ page, doc }) => {
  doc.guide('link-a-transaction-to-a-bill-or-paycheck');
  await page.goto('/transactions');
  await page.getByRole('button', { name: 'Record a transaction' }).click();
  const dialog = page.getByRole('dialog');
  await dialog.getByLabel('Amount').fill('92.15');
  await dialog.getByLabel('Who it was with').fill('Greenfield Market');
  await dialog.getByRole('button', { name: 'Save' }).click();
  const warning = page.getByRole('dialog', { name: 'Already recorded?' });
  await expect(warning).toBeVisible();
  await doc.capture(
    'already-recorded',
    'The Already recorded? window listing a Greenfield Market payment for $92.15, with Save anyway and Cancel buttons.',
    { focus: warning },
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
    .filter({ has: page.getByText('Council tax', { exact: true }) })
    .first();
  // The corrections are under the row's More (Redesign A).
  await bill.locator('summary').filter({ hasText: 'More for Council tax' }).click();
  await doc.capture(
    'bills-button',
    'The Council tax row with More open, with Use a transaction already recorded circled.',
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
