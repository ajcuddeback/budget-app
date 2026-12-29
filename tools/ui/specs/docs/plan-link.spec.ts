import { expect, test } from '../../helpers/doc-capture.js';
import { mockApi } from '../../helpers/mock-api.js';
import {
  openAddSpending,
  openLedger,
  openMoreFields,
  openRow,
  panelRow,
} from '../../helpers/ledger.js';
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

/** Add spending, with an amount and a place typed: the bill list is read once both are in. */
async function openForm(page: Page, amount: string, payee: string, direction = 'Money out') {
  await openLedger(page);
  const dialog = await openAddSpending(page);
  if (direction !== 'Money out') {
    await dialog.getByLabel(direction).check();
  }
  await dialog.getByLabel('How much?').fill(amount);
  await dialog.getByLabel(direction === 'Money in' ? 'From?' : 'Where?').fill(payee);
  return dialog;
}

test('@doc Pays a bill on the transaction form', async ({ page, doc }) => {
  doc.guide('link-a-transaction-to-a-bill-or-paycheck');
  const dialog = await openForm(page, '186.00', 'Council');
  const line = dialog.getByText('Pays the Council tax bill · Suggested');
  await expect(line).toBeVisible();
  await doc.capture(
    'pays-a-bill',
    'The Add spending window with 186.00 and Council filled in. A line reads Pays the Council tax bill · Suggested, with Change beside it.',
    { highlight: line, step: 1 },
  );

  await dialog.getByRole('button', { name: 'Change', exact: true }).click();
  await expect(dialog.getByLabel(/Remember: Council charges/)).toBeVisible();
  await doc.capture(
    'bill-chosen',
    'The same window with Council tax, due Aug 10, 2026, $186.00 in Pays a bill, and a Remember: Council charges of about $186.00 to Everyday Checking pay this bill box under it.',
    { highlight: dialog.getByLabel('Pays a bill'), step: 2 },
  );

  await dialog.getByLabel(/Remember: Council charges/).check();
  await dialog.getByRole('button', { name: 'Save', exact: true }).click();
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
  await openMoreFields(dialog);
  await expect(dialog.getByLabel('Pays a bill')).toHaveValue('');
  await doc.capture(
    'no-match',
    'The window for a 12.00 payment to Corner Shop: Pays a bill is set to Not linked, with Optional. Marks that bill paid with this payment. under it, and You can also link it later from the transaction.',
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
  const dialog = await openForm(page, '12.00', 'Corner Shop');
  await openMoreFields(dialog);
  await expect(dialog.getByLabel('Pays a bill')).toBeDisabled();
  await expect(dialog.getByLabel('Pays a bill')).toContainText(
    'No bills due within a week of this date',
  );
  await doc.capture(
    'none-near',
    'The Pays a bill list dimmed and reading No bills due within a week of this date, with You can also link it later from the transaction underneath.',
    { highlight: dialog.getByLabel('Pays a bill') },
  );
});

test('@doc also record against a debt', async ({ page, doc }) => {
  doc.guide('link-a-transaction-to-a-bill-or-paycheck');
  const dialog = await openForm(page, '342.00', 'Ally Auto');
  await expect(dialog.getByText('Pays the Car payment bill · Suggested')).toBeVisible();
  await dialog.getByRole('button', { name: 'Change', exact: true }).click();
  await dialog.getByLabel('Also record this against Car loan').check();
  await doc.capture(
    'debt',
    'The window for a payment to Ally Auto, after selecting Change: Pays a bill is set to Car payment, due Aug 5, 2026, $342.00, and Also record this against Car loan is ticked and circled.',
    { highlight: dialog.getByLabel('Also record this against Car loan'), step: 4 },
  );
});

test('@doc money in offers a paycheck', async ({ page, doc }) => {
  doc.guide('link-a-transaction-to-a-bill-or-paycheck');
  const dialog = await openForm(page, '3200.00', 'Northwind Systems', 'Money in');
  const line = dialog.getByText('Salary paycheck · Suggested');
  await expect(line).toBeVisible();
  await doc.capture(
    'paycheck-field',
    'The Add spending window with Money in chosen and Northwind Systems typed in From?. A line reads Salary paycheck · Suggested, with Change beside it.',
    { highlight: line, step: 1 },
  );
});

test('@doc already recorded', async ({ page, doc }) => {
  doc.guide('link-a-transaction-to-a-bill-or-paycheck');
  const dialog = await openForm(page, '92.15', 'Greenfield Market');
  await dialog.getByRole('button', { name: 'Save', exact: true }).click();
  const warning = page.getByRole('dialog', { name: 'Already recorded?' });
  await expect(warning).toBeVisible();
  await doc.capture(
    'already-recorded',
    'The Already recorded? window: These look like the same payment, one row for Aug 20, 2026, Greenfield Market, -$92.15, and the buttons Save anyway and Cancel.',
    { focus: warning },
  );
});

test('@doc link money in to a paycheck', async ({ page, doc }) => {
  doc.guide('link-a-transaction-to-a-bill-or-paycheck');
  await openLedger(page);
  const panel = await openRow(page, /^Northwind Systems/);
  const match = panelRow(panel, 'Match to a bill or debt');
  await doc.capture(
    'paycheck-button',
    'The details of a Northwind Systems deposit of $3,200.00, with Match to a bill or debt circled.',
    { highlight: match, step: 3 },
  );
  await match.click();
  const question = page.getByRole('region', { name: 'Is this a paycheck you expected?' });
  await expect(question).toBeVisible();
  await doc.capture(
    'paycheck-question',
    'The Is this a paycheck you expected? card with the Salary paycheck picked and Mark paycheck received below it.',
    { focus: question, step: 4 },
  );
});

test('@doc a linked row and unlinking', async ({ page, doc }) => {
  doc.guide('link-a-transaction-to-a-bill-or-paycheck');
  await openLedger(page);
  const panel = await openRow(page, /^Fairview Lettings/);
  const match = panelRow(panel, 'Match to a bill or debt');
  await doc.capture(
    'linked-row',
    'The details of the Rent transaction, with Match to a bill or debt reading Paid Rent bill, circled.',
    { highlight: match, step: 2 },
  );
  await match.click();
  const counted = page.getByRole('region', { name: 'Counted in your plan' });
  await expect(counted).toBeVisible();
  await doc.capture(
    'unlink',
    'The Counted in your plan card saying Counted as the Rent bill due Aug 1, 2026, with Unlink and Close buttons.',
    { focus: counted, step: 3 },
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
