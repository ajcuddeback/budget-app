import type { Page } from '@playwright/test';
import { DEMO_TRANSACTIONS } from '../../fixtures/demo-data.js';
import { mockApi } from '../../helpers/mock-api.js';
import { mockBank } from '../../helpers/mock-bank.js';
import { expect, test } from '../../helpers/ui-test.js';

/**
 * Moves between the household's own accounts (ADR-0082's 2026-12-30 amendment): "Is this a transfer
 * to {account}?" in Needs you, and *This is a transfer…* listing the exact other half first, tagged
 * *Same amount*, with nothing chosen. Values invented. Both viewports, both themes.
 */

const OUT = {
  ...DEMO_TRANSACTIONS[0],
  id: 'txn-9401',
  accountId: 'acc-0002',
  accountName: 'Emergency Fund',
  date: '2026-08-19',
  amount: '-612.40',
  payeeId: null,
  payeeName: 'Overdraft to Everyday Checking',
  status: 'CLEARED',
  synced: true,
};

const IN = {
  ...OUT,
  id: 'txn-9402',
  accountId: 'acc-0001',
  accountName: 'Everyday Checking',
  amount: '612.40',
  payeeName: 'From Emergency Fund',
};

const CARD_SPEND = {
  ...OUT,
  id: 'txn-9403',
  accountId: 'acc-0003',
  accountName: 'Travel Card',
  amount: '-14.72',
  payeeName: 'Corner Cafe',
};

function pairRow(row: typeof OUT) {
  return {
    transactionId: row.id,
    accountId: row.accountId,
    accountName: row.accountName,
    date: row.date,
    amount: row.amount,
    currency: 'USD',
    payeeName: row.payeeName,
    note: null,
  };
}

async function start(page: Page, dark: boolean) {
  if (dark) {
    await page.addInitScript(() => localStorage.setItem('budget-owl.theme', 'dark'));
  }
  await page.clock.setFixedTime(new Date('2026-08-20T12:00:00Z'));
  await mockApi(page, { session: 'owner' });
  await mockBank(page, { pairs: true });
}

type Ui = Parameters<Parameters<typeof test>[2]>[0]['ui'];

async function check(ui: Ui, label: string) {
  await ui.shot(label);
  expect(await ui.a11y(label)).toBe(0);
  await ui.noOverflow();
  ui.noErrors();
}

for (const dark of [false, true]) {
  const theme = dark ? '-dark' : '';

  test.describe(`moves between your own accounts${dark ? ', dark' : ''}`, () => {
    test('Needs you asks "Transfer to Everyday Checking?"', async ({ page, ui }) => {
      await start(page, dark);
      await page.route('**/api/bank-pairs', (route) =>
        route.fulfill({
          json: {
            paired: [],
            questions: [{ row: pairRow(OUT), candidates: [pairRow(IN)], kind: 'IS_TRANSFER' }],
            waiting: [],
          },
        }),
      );
      await page.goto('/needs-you');
      await expect(page.getByText('Transfer to Everyday Checking?')).toBeVisible();
      await expect(page.getByRole('button', { name: 'Yes' })).toBeVisible();
      await check(ui, `pair-is-transfer${theme}`);
    });

    test('This is a transfer… lists the exact other half first, tagged', async ({ page, ui }) => {
      await start(page, dark);
      await page.route('**/api/transactions?*', (route) =>
        route.fulfill({
          json: {
            content: [CARD_SPEND, OUT, ...DEMO_TRANSACTIONS.slice(0, 3)],
            pageTotal: null,
            pageTotalCurrency: null,
            page: 0,
            size: 50,
            totalElements: 5,
            totalPages: 1,
          },
        }),
      );
      await page.route('**/api/bank-pairs/rows/txn-9401/suggestions', (route) =>
        route.fulfill({ json: { suggestions: [IN] } }),
      );
      await page.goto('/transactions');
      await page.getByRole('button', { name: /^Overdraft to Everyday Checking,/ }).click();
      await page.getByRole('button', { name: /This is a transfer/ }).click();
      const dialog = page.getByRole('dialog');
      await expect(dialog.getByText('Same amount')).toBeVisible();
      await expect(dialog.getByRole('heading', { name: 'Pair as a transfer' })).toBeVisible();
      // The filters fold away until asked for.
      await expect(dialog.getByLabel('Other account')).toHaveCount(0);
      await expect(dialog.getByText('Corner Cafe')).toHaveCount(0);
      expect(await dialog.getByRole('radio', { checked: true }).count()).toBe(0);
      await check(ui, `pair-same-amount${theme}`);
    });
  });
}
