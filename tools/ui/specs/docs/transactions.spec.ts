import { expect, test } from '../../helpers/doc-capture.js';
import { mockApi } from '../../helpers/mock-api.js';
import {
  formDialog,
  ledger,
  ledgerFilters,
  openAddSpending,
  openLedger,
  openMoreFields,
  openRow,
  panelRow,
} from '../../helpers/ledger.js';

/**
 * Screens for record-a-transaction and give-a-transaction-a-category, on the redesigned ledger:
 * a row is one button, and what can be done with it is in the detail panel beside the list.
 *
 * Everything renders from tools/ui/fixtures/demo-data.ts (ADR-0013) — no backend, no database,
 * no real money anywhere near a screenshot.
 */

test.beforeEach(async ({ page }) => {
  await page.setViewportSize({ width: 1280, height: 720 });
  await mockApi(page, { session: 'owner' });
});

test('@doc the ledger, and recording a transaction', async ({ page, doc }) => {
  doc.guide('record-a-transaction');

  await openLedger(page);
  await expect(page.getByRole('heading', { name: 'Transactions', level: 1 })).toBeVisible();
  await doc.capture(
    'ledger',
    'The Transactions screen: what has happened to your money, newest first, with the Add spending button circled.',
    {
      fullPage: true,
      highlight: page.getByRole('button', { name: 'Add spending' }).first(),
      step: 2,
    },
  );

  const dialog = await openAddSpending(page);
  await doc.capture(
    'form',
    "The Add spending window as it opens, with Money out chosen and today's date already filled in.",
    { step: 3 },
  );

  await dialog.getByLabel('How much?').fill('18.40');
  await dialog.getByLabel('Where?').fill('Green');
  await doc.capture(
    'payee',
    'The Where? box with "Green" typed, showing Greenfield Market suggested underneath.',
    { step: 5 },
  );

  await dialog.getByLabel('Where?').fill('Greenfield Market');
  const envelopes = dialog.getByRole('group', { name: 'Which envelope?' });
  await envelopes.locator('label', { hasText: 'Groceries' }).click();
  await expect(envelopes.getByRole('radio', { name: /^Groceries · / })).toBeChecked();
  await doc.capture('envelope', 'The Which envelope? choices, with Groceries chosen.', {
    highlight: envelopes,
    step: 6,
  });

  await openMoreFields(dialog);
  await dialog.getByLabel('Category').selectOption({ label: 'Groceries' });
  await doc.capture(
    'filled',
    'The filled-in window: 18.40 out of Everyday Checking, Greenfield Market, Groceries.',
    { step: 10 },
  );
});

test('@doc what a transaction pays for, and putting one in an envelope', async ({ page, doc }) => {
  doc.guide('record-a-transaction');

  await openLedger(page);
  await doc.capture(
    'chips',
    'The list: two Greenfield Market purchases marked with the Groceries envelope, the rent marked Paid Rent bill, and the spending that is in neither.',
    { focus: ledger(page) },
  );

  const panel = await openRow(page, /^Corner Kitchen/);
  await panelRow(panel, 'Put in an envelope').click();
  const dialog = formDialog(page);
  await dialog.getByLabel('Envelope').selectOption({ label: 'Eating Out' });
  await doc.capture(
    'put-in-envelope',
    'The Put in envelope window for the Corner Kitchen purchase, with Eating Out chosen.',
    { step: 3 },
  );
});

test('@doc marking a pending transaction cleared', async ({ page, doc }) => {
  doc.guide('record-a-transaction');

  await openLedger(page);
  const panel = await openRow(page, /^Greenfield Market, minus \$92\.15/);
  const clear = panel.getByRole('button', { name: 'Mark cleared' });
  await expect(clear).toBeVisible();
  await doc.capture(
    'mark-cleared',
    'A pending Greenfield Market purchase open beside the list, with its Mark cleared button circled.',
    { highlight: clear },
  );
});

test('@doc the work queue for transactions that need a category', async ({ page, doc }) => {
  doc.guide('give-a-transaction-a-category');

  await openLedger(page);
  const filter = ledgerFilters(page).getByRole('button', { name: /^Needs a category/ });
  await doc.capture(
    'needs-a-category',
    'A transaction in the list marked "Needs a category", with the Needs a category filter button circled.',
    { fullPage: true, highlight: filter, step: 2 },
  );

  await filter.click();
  await expect(filter).toHaveAttribute('aria-pressed', 'true');
  await doc.capture('filtered', 'The list narrowed to just the transactions that still need a category.', {
    fullPage: true,
    step: 3,
  });

  const panel = await openRow(page, /^Greenfield Market, minus \$92\.15/);
  await panelRow(panel, 'What was it?').click();
  await expect(formDialog(page).getByLabel('Category')).toBeVisible();
  await doc.capture('choose', 'The Edit transaction window with the Category list.', { step: 5 });
});
