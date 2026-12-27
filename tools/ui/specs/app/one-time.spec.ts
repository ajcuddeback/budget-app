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

      // The marker and the "Once, on …" line are the row's facts, under its More (Redesign A).
      const refund = page
        .getByRole('region', { name: 'Coming in', exact: true })
        .getByRole('listitem')
        .filter({ hasText: 'Tax refund' })
        .first();
      await refund.locator('summary').filter({ hasText: 'More for Tax refund' }).click();
      await expect(refund.getByText('One time', { exact: true })).toBeVisible();
      await expect(refund.getByText(/Once, on \w+ 12, \d{4}/).first()).toBeVisible();

      const vet = page
        .getByRole('region', { name: 'Your bills' })
        .getByRole('listitem')
        .filter({ hasText: 'Vet visit' })
        .first();
      await vet.locator('summary').filter({ hasText: 'More for Vet visit' }).click();
      await expect(vet.getByText('One time', { exact: true })).toBeVisible();
      await expect(vet.getByText(/Once, on \w+ 18, \d{4}/).first()).toBeVisible();

      await ui.shot(`one-time-budget-${theme}`);
      expect(await ui.a11y(`the Budget page with one-time items, ${theme}`)).toBe(0);
      await ui.noOverflow();
      ui.noErrors();
    });

    test('tells two one-time Bonus sources apart by date (#129)', async ({ page, ui }) => {
      await mockApi(page, { session: 'owner', twoBonuses: true });
      await page.goto('/bills');
      const bonuses = page
        .getByRole('region', { name: 'Coming in', exact: true })
        .getByRole('listitem')
        .filter({ hasText: /^\s*Bonus/ });
      await expect(bonuses).toHaveCount(2);
      // Redesign A: a paycheck row is its source's name, its full date read beside it, and the
      // date again in the visible line under it ("Expected Aug 5 · Everyday Checking").
      for (const [index, day] of [
        [0, 5],
        [1, 20],
      ] as const) {
        const bonus = bonuses.nth(index);
        await expect(bonus.getByText('Bonus', { exact: true }).first()).toBeVisible();
        await expect(bonus).toContainText(new RegExp(`Bonus\\s*\\w+ ${day}, \\d{4}`));
        await expect(bonus.getByText(new RegExp(`^(Expected|Received) \\w+ ${day}\\b`))).toBeVisible();
      }

      await ui.shot(`one-time-two-bonuses-${theme}`);
      expect(await ui.a11y(`two same-named one-time incomes, ${theme}`)).toBe(0);
      await ui.noOverflow();
      ui.noErrors();
    });

    test('adds a one-time income with one date and no hourly pay', async ({ page, ui }) => {
      await page.goto('/bills');
      await page.getByRole('button', { name: 'Add a paycheck' }).first().click();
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
