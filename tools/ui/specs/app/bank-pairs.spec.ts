import type { Page } from '@playwright/test';
import { DEMO_TRANSACTIONS } from '../../fixtures/demo-data.js';
import { mockApi, type MockSession } from '../../helpers/mock-api.js';
import { mockBank } from '../../helpers/mock-bank.js';
import { expect, test } from '../../helpers/ui-test.js';

/**
 * Card payments and transfers matched between bank-linked accounts (ADR-0082,
 * `docs/features/bank-connections.md` rule 28c): Home's one line, "Needs you" with what was
 * matched and the questions, and a card payment waiting in the ledger. Both viewports, both themes.
 */

async function start(page: Page, session: MockSession = 'owner', dark = false) {
  if (dark) {
    await page.addInitScript(() => localStorage.setItem('budget-owl.theme', 'dark'));
  }
  await page.clock.setFixedTime(new Date('2026-08-20T12:00:00Z'));
  await mockApi(page, { session });
  return mockBank(page, { pairs: true });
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

  test.describe(`matched from your bank${dark ? ', dark' : ''}`, () => {
    test('Home says once what was matched, and Review opens Needs you', async ({ page, ui }) => {
      const calls = await start(page, 'owner', dark);
      await page.goto('/');
      const line = page.getByText('Nightjar Budget matched 1 thing from your bank');
      await expect(line).toBeVisible();
      await check(ui, `bank-pairs-home${theme}`);

      await page.getByRole('link', { name: 'Review' }).click();
      await expect(page.getByRole('heading', { name: 'Needs you', level: 1 })).toBeVisible();
      await expect(page.getByRole('heading', { name: 'Done for you' })).toBeVisible();
      await expect(
        page.getByText('Paired the $500.00 card payment from Everyday Checking'),
      ).toBeVisible();
      await expect(page.getByText('Which account paid this?')).toBeVisible();
      await expect(page.getByText("Paid from an account Nightjar Budget doesn't track?")).toBeVisible();
      await check(ui, `bank-pairs-needs-you${theme}`);

      await page.getByRole('button', { name: 'Choose the account' }).click();
      await expect(page.getByRole('button', { name: /Emergency Fund ·/ })).toBeVisible();
      await check(ui, `bank-pairs-choose${theme}`);
      await page.getByRole('button', { name: /Emergency Fund ·/ }).click();
      await expect(
        page.getByText('Paired. It now counts as money between your accounts.'),
      ).toBeVisible();
      expect(calls.some((one) => one.path === '/api/bank-pairs/rows/txn-9311/answer')).toBe(true);

      await page.getByRole('button', { name: 'Undo' }).click();
      await expect(page.getByText('Undone. Both are back as they were.')).toBeVisible();
      await expect(page.getByRole('heading', { name: 'Done for you' })).toHaveCount(0);
    });

    test('the ledger says a card payment is waiting for the bank', async ({ page, ui }) => {
      await start(page, 'owner', dark);
      await page.route('**/api/transactions?*', (route) =>
        route.fulfill({
          json: {
            content: [
              {
                ...DEMO_TRANSACTIONS[0],
                id: 'txn-9331',
                accountId: 'acc-0003',
                accountName: 'Travel Card',
                date: '2026-08-19',
                amount: '40.00',
                payeeName: 'PAYMENT THANK YOU',
                status: 'CLEARED',
                synced: true,
              },
              ...DEMO_TRANSACTIONS.slice(0, 3),
            ],
            pageTotal: '0.00',
            pageTotalCurrency: 'USD',
            page: 0,
            size: 50,
            totalElements: 4,
            totalPages: 1,
          },
        }),
      );
      await page.goto('/transactions');
      await expect(page.getByText('Card payment · waiting for your bank account')).toBeVisible();
      await check(ui, `bank-pairs-waiting${theme}`);
    });
  });
}

test('a viewer reads what was matched and the questions, and presses nothing', async ({
  page,
  ui,
}) => {
  await start(page, 'viewer');
  // The old address of the questions is kept, and lands on Needs you.
  await page.goto('/bank-connections/questions');
  await expect.poll(() => new URL(page.url()).pathname).toBe('/needs-you');
  await expect(page.getByText('Which account paid this?')).toBeVisible();
  await expect(page.getByRole('button', { name: 'Undo' })).toHaveCount(0);
  await expect(page.getByRole('button', { name: 'Choose the account' })).toHaveCount(0);
  await check(ui, 'bank-pairs-viewer');
});
