import { DEMO_TRANSACTIONS } from '../../fixtures/demo-data.js';
import { mockApi } from '../../helpers/mock-api.js';
import { expect, test } from '../../helpers/ui-test.js';

/**
 * The Mark received dialog's two ways to account for the money (#87, #115,
 * `docs/features/bills-and-income.md`).
 *
 * "Add to {account}" records the deposit: the request carries `recordDeposit: true` and the row
 * says where the money went. "Use a deposit already recorded" links one and records nothing new:
 * the request carries only the deposit's id. Both carry `requireDeposit`, so receiving is never a
 * bare tick. Run in both viewports (the two Playwright projects) and both themes.
 */
for (const theme of ['light', 'dark'] as const) {
  test.describe(`recording a paycheck's deposit, ${theme} theme`, () => {
    test.beforeEach(async ({ page }) => {
      await page.addInitScript((value) => localStorage.setItem('budget-owl.theme', value), theme);
    });

    async function openMore(paycheck: import('@playwright/test').Locator) {
      await paycheck.locator('summary').filter({ hasText: 'More for Salary' }).click();
    }

    async function openDialog(page: import('@playwright/test').Page) {
      await page.goto('/bills');
      await expect(page.locator('html')).toHaveAttribute('data-theme', theme);
      // Redesign A: one row per paycheck under Coming in; where it went and Undo are under More.
      const paycheck = page
        .getByRole('region', { name: 'Coming in', exact: true })
        .getByRole('listitem')
        .filter({ has: page.getByText('Salary', { exact: true }) })
        .first();
      await paycheck.getByRole('button', { name: /^Mark received/ }).click();
      return { paycheck, dialog: page.getByRole('dialog') };
    }

    test('records the deposit by default and says where it went', async ({ page, ui }) => {
      const calls = await mockApi(page, { session: 'owner' });
      const { paycheck, dialog } = await openDialog(page);

      const box = dialog.getByLabel('Add to Everyday Checking');
      await expect(box).toBeChecked();
      await ui.shot(`bills-deposit-ticked-${theme}`);
      expect(await ui.a11y(`the received dialog, ticked, ${theme}`)).toBe(0);
      await ui.noOverflow();

      await dialog.getByRole('button', { name: 'Mark received', exact: true }).click();
      await expect
        .poll(() => calls.some((c) => c.method === 'PUT' && c.path.includes('/paychecks/')))
        .toBe(true);
      expect(calls.find((c) => c.method === 'PUT')!.body).toMatchObject({
        recordDeposit: true,
        requireDeposit: true,
      });
      await openMore(paycheck);
      await expect(paycheck).toContainText('In Everyday Checking');
      await ui.shot(`bills-deposit-recorded-${theme}`);
      ui.noErrors();
    });

    test('opens on the deposit the server suggests, and links it with one confirm', async ({
      page,
      ui,
    }) => {
      const calls = await mockApi(page, { session: 'owner', recorded: 'suggest' });
      const { paycheck, dialog } = await openDialog(page);

      await expect(dialog.getByLabel('Use a deposit already recorded')).toBeChecked();
      await expect(dialog.getByLabel('Deposit', { exact: true })).toHaveValue('txn-7001');
      await expect(dialog.getByText('Suggested: you linked this payee before')).toBeVisible();
      await ui.shot(`bills-deposit-suggested-${theme}`);
      expect(await ui.a11y(`the received dialog, suggested, ${theme}`)).toBe(0);
      await ui.noOverflow();

      await dialog.getByRole('button', { name: 'Mark received', exact: true }).click();
      await expect
        .poll(() => calls.some((c) => c.method === 'PUT' && c.path.includes('/paychecks/')))
        .toBe(true);
      expect(calls.find((c) => c.method === 'PUT')!.body).toEqual({
        transactionId: 'txn-7001',
        requireDeposit: true,
      });
      await openMore(paycheck);
      await expect(paycheck.getByRole('button', { name: 'Undo' })).toBeVisible();
      ui.noErrors();
    });

    test('uses a deposit already recorded, read from the ledger on an older server', async ({
      page,
      ui,
    }) => {
      const calls = await mockApi(page, { session: 'owner', recorded: 'unsupported' });
      // A pay-day deposit nobody has linked yet, near the 28th of the month on screen.
      const now = new Date();
      const payDay = `${now.getFullYear()}-${`${now.getMonth() + 1}`.padStart(2, '0')}-28`;
      await page.route('**/api/transactions?*', (route) =>
        route.fulfill({
          json: {
            content: [
              {
                ...DEMO_TRANSACTIONS[0],
                id: 'txn-7001',
                date: payDay,
                amount: '3200.00',
                payeeName: 'Northwind Systems',
                status: 'CLEARED',
              },
            ],
            pageTotal: '3200.00',
            pageTotalCurrency: 'USD',
            page: 0,
            size: 50,
            totalElements: 1,
            totalPages: 1,
          },
        }),
      );
      const { paycheck, dialog } = await openDialog(page);

      await dialog.getByLabel('Use a deposit already recorded').check();
      const deposit = dialog.getByLabel('Deposit', { exact: true });
      await expect(deposit).toBeVisible();
      await deposit.selectOption({ index: 1 });
      await ui.shot(`bills-deposit-link-${theme}`);
      expect(await ui.a11y(`the received dialog, linking, ${theme}`)).toBe(0);
      await ui.noOverflow();

      await dialog.getByRole('button', { name: 'Mark received', exact: true }).click();
      await expect
        .poll(() => calls.some((c) => c.method === 'PUT' && c.path.includes('/paychecks/')))
        .toBe(true);
      const body = calls.find((c) => c.method === 'PUT')!.body as Record<string, unknown>;
      expect(body).toEqual({ transactionId: 'txn-7001', requireDeposit: true });
      await openMore(paycheck);
      await expect(paycheck.getByRole('button', { name: 'Undo' })).toBeVisible();
      await expect(paycheck).not.toContainText('In Everyday Checking');
      ui.noErrors();
    });

    test('with no account and no deposit to link, says to record one first', async ({
      page,
      ui,
    }) => {
      // The source has no account, and there is no deposit anywhere near the pay date.
      await mockApi(page, { session: 'owner', incomeWithoutAccount: true });
      await page.route('**/deposit-candidates*', (route) =>
        route.fulfill({
          json: {
            currency: 'USD',
            transactions: [],
            truncated: false,
            debtPrompt: false,
            existingPayment: null,
          },
        }),
      );
      const { dialog } = await openDialog(page);

      await expect(dialog.getByText('Record the deposit in Transactions first')).toBeVisible();
      await expect(
        dialog.getByRole('button', { name: 'Mark received', exact: true }),
      ).toBeDisabled();
      await expect(dialog.getByRole('link', { name: 'Open Transactions' })).toBeVisible();
      await ui.shot(`bills-received-record-first-${theme}`);
      expect(await ui.a11y(`the received dialog, record first, ${theme}`)).toBe(0);
      await ui.noOverflow();
      ui.noErrors();
    });
  });
}
