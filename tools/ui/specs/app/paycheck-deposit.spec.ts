import { mockApi } from '../../helpers/mock-api.js';
import { expect, test } from '../../helpers/ui-test.js';

/**
 * The Received dialog's "Add to {account}" box (#87, `docs/features/bills-and-income.md`).
 *
 * Ticked, the request carries `recordDeposit: true` and the row says where the money went;
 * unticked it carries `false` and the row says nothing. Run in both viewports (the two Playwright
 * projects) and both themes.
 */
for (const theme of ['light', 'dark'] as const) {
  test.describe(`recording a paycheck's deposit, ${theme} theme`, () => {
    test.beforeEach(async ({ page }) => {
      await page.addInitScript((value) => localStorage.setItem('budget-owl.theme', value), theme);
    });

    async function openDialog(page: import('@playwright/test').Page) {
      await page.goto('/bills');
      await expect(page.locator('html')).toHaveAttribute('data-theme', theme);
      const paycheck = page
        .locator('.income-source, article, li')
        .filter({ hasText: 'Salary' })
        .locator('.paycheck')
        .first();
      await paycheck.getByRole('button', { name: 'Received' }).click();
      return { paycheck, dialog: page.getByRole('dialog') };
    }

    test('ticked by default, records the deposit and says where it went', async ({ page, ui }) => {
      const calls = await mockApi(page, { session: 'owner' });
      const { paycheck, dialog } = await openDialog(page);

      const box = dialog.getByLabel('Add to Everyday Checking');
      await expect(box).toBeChecked();
      await ui.shot(`bills-deposit-ticked-${theme}`);
      expect(await ui.a11y(`the received dialog, ticked, ${theme}`)).toBe(0);
      await ui.noOverflow();

      await dialog.getByRole('button', { name: 'Received' }).click();
      await expect
        .poll(() => calls.some((c) => c.method === 'PUT' && c.path.includes('/paychecks/')))
        .toBe(true);
      expect(calls.find((c) => c.method === 'PUT')!.body).toMatchObject({ recordDeposit: true });
      await expect(paycheck).toContainText('In Everyday Checking');
      await ui.shot(`bills-deposit-recorded-${theme}`);
      ui.noErrors();
    });

    test('unticked, sends false and leaves no note', async ({ page, ui }) => {
      const calls = await mockApi(page, { session: 'owner' });
      const { paycheck, dialog } = await openDialog(page);

      const box = dialog.getByLabel('Add to Everyday Checking');
      await box.uncheck();
      await expect(box).not.toBeChecked();
      await ui.shot(`bills-deposit-unticked-${theme}`);
      expect(await ui.a11y(`the received dialog, unticked, ${theme}`)).toBe(0);

      await dialog.getByRole('button', { name: 'Received' }).click();
      await expect
        .poll(() => calls.some((c) => c.method === 'PUT' && c.path.includes('/paychecks/')))
        .toBe(true);
      expect(calls.find((c) => c.method === 'PUT')!.body).toMatchObject({ recordDeposit: false });
      await expect(paycheck.getByRole('button', { name: 'Undo' })).toBeVisible();
      await expect(paycheck).not.toContainText('In Everyday Checking');
      ui.noErrors();
    });
  });
}
