import { mockApi } from '../../helpers/mock-api.js';
import { expect, test } from '../../helpers/ui-test.js';

/**
 * One-time income and bills (#104): `docs/features/bills-and-income.md`, "One-time income and
 * bills (#104)". Both viewports (the two projects) and both themes.
 *
 * The rules a redesign must not drop: a one-time item is **marked** as one time and described as
 * "Once, on <date>"; its form asks for **one date** and nothing a repeating schedule would; and a
 * one-time **income is fixed pay**, so Hourly is not offered.
 */
for (const theme of ['light', 'dark'] as const) {
  test.describe(`one-time items, ${theme} theme`, () => {
    test.beforeEach(async ({ page }) => {
      await page.addInitScript((value) => localStorage.setItem('budget-owl.theme', value), theme);
      await mockApi(page, { session: 'owner', oneTime: true });
    });

    test('shows them on the Budget page with a marker and their date', async ({ page, ui }) => {
      await page.goto('/bills');
      await expect(page.locator('html')).toHaveAttribute('data-theme', theme);

      const refund = page
        .getByRole('region', { name: 'Income' })
        .getByRole('listitem')
        .filter({ hasText: 'Tax refund' })
        .first();
      await expect(refund).toContainText('One time');
      await expect(refund).toContainText(/Once, on \w+ 12, \d{4}/);

      const vet = page
        .getByRole('region', { name: 'Your bills' })
        .getByRole('listitem')
        .filter({ hasText: 'Vet visit' })
        .first();
      await expect(vet).toContainText('One time');
      await expect(vet).toContainText(/Once, on \w+ 18, \d{4}/);

      await ui.shot(`one-time-budget-${theme}`);
      expect(await ui.a11y(`the Budget page with one-time items, ${theme}`)).toBe(0);
      await ui.noOverflow();
      ui.noErrors();
    });

    test('tells two one-time Bonus sources apart by date (#129)', async ({ page, ui }) => {
      await mockApi(page, { session: 'owner', twoBonuses: true });
      await page.goto('/bills');
      const bonuses = page
        .getByRole('region', { name: 'Income' })
        .getByRole('listitem')
        .filter({ hasText: /^\s*Bonus/ });
      await expect(bonuses).toHaveCount(2);
      await expect(bonuses.nth(0)).toContainText(/Bonus\s*·\s*\w+ 5, \d{4}/);
      await expect(bonuses.nth(1)).toContainText(/Bonus\s*·\s*\w+ 20, \d{4}/);

      await ui.shot(`one-time-two-bonuses-${theme}`);
      expect(await ui.a11y(`two same-named one-time incomes, ${theme}`)).toBe(0);
      await ui.noOverflow();
      ui.noErrors();
    });

    test('adds a one-time income with one date and no hourly pay', async ({ page, ui }) => {
      await page.goto('/bills');
      await page.getByRole('button', { name: 'Add an income source' }).first().click();
      const dialog = page.getByRole('dialog');
      await expect(dialog.getByLabel('Hourly')).toBeVisible();

      await dialog.getByLabel('How often').selectOption('ONE_TIME');

      await expect(dialog.getByLabel('Date', { exact: true })).toBeVisible();
      await expect(dialog.getByLabel(/Day of the month/i)).toHaveCount(0);
      await expect(dialog.getByLabel(/Weekday/i)).toHaveCount(0);
      await expect(dialog.getByLabel('Hourly')).toHaveCount(0);

      await ui.shot(`one-time-add-income-${theme}`);
      expect(await ui.a11y(`the add-income form, one time, ${theme}`)).toBe(0);
      await ui.noOverflow();
      ui.noErrors();
    });

    test('adds a one-time bill with one date', async ({ page, ui }) => {
      await page.goto('/bills').then(() =>
        page
          .getByRole('button', { name: /Add a bill|Add your first bill/ })
          .first()
          .click(),
      );
      const dialog = page.getByRole('dialog');
      await dialog.getByLabel('How often').selectOption('ONE_TIME');

      await expect(dialog.getByLabel('Date', { exact: true })).toBeVisible();
      await expect(dialog.getByLabel(/Day of the month/i)).toHaveCount(0);

      await ui.shot(`one-time-add-bill-${theme}`);
      expect(await ui.a11y(`the add-a-bill form, one time, ${theme}`)).toBe(0);
      await ui.noOverflow();
      ui.noErrors();
    });
  });
}
