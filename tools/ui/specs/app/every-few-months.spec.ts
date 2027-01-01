import { mockApi } from '../../helpers/mock-api.js';
import { expect, test } from '../../helpers/ui-test.js';

/**
 * Every few months, and irregular bills in sight (#210): `docs/features/bills-and-income.md`,
 * "Every few months" and "An irregular bill is listed until it is paid". Both viewports (the two
 * projects) and both themes.
 *
 * The rules a redesign must not drop: the schedule is **one row**, "Every [3] months", above a
 * **First due** date and with no Starts on; a bill every few months says when it is **next** due;
 * and an irregular bill is listed **with the bills to pay**, in one line, "No set date · Not counted
 * until paid", with Mark paid.
 */
for (const theme of ['light', 'dark'] as const) {
  test.describe(`every few months, ${theme} theme`, () => {
    test.beforeEach(async ({ page }) => {
      await page.addInitScript((value) => localStorage.setItem('budget-owl.theme', value), theme);
      // The fixtures live in August 2026: the page reads "this month" from the browser's clock.
      await page.clock.setFixedTime(new Date('2026-08-20T12:00:00Z'));
      await mockApi(page, { session: 'owner', everyFewMonths: true });
    });

    test('lists an irregular bill with the bills to pay, not counted until paid', async ({
      page,
      ui,
    }) => {
      await page.goto('/bills');
      await expect(page.locator('html')).toHaveAttribute('data-theme', theme);

      const toPay = page.getByRole('region', { name: 'Still to pay' });
      const vet = toPay.getByRole('listitem').filter({ hasText: 'Vet' }).first();
      await expect(vet.getByText('No set date · Not counted until paid')).toBeVisible();
      await expect(vet.getByRole('button', { name: /Mark paid/ })).toBeVisible();

      // The quarterly water bill has nothing in August, and says when it is next due.
      const notDue = page.getByRole('region', { name: 'Not due this month' });
      const water = notDue.getByRole('listitem').filter({ hasText: 'Water' }).first();
      await expect(water.getByText(/^Every 3 months · next \w+ \d+$/).first()).toBeVisible();

      await vet.scrollIntoViewIfNeeded();
      await ui.shot(`every-few-months-budget-${theme}`);
      expect(await ui.a11y(`the Budget page with an irregular bill, ${theme}`)).toBe(0);
      await ui.noOverflow();
      ui.noErrors();
    });

    test('adds a bill every few months as one row and a First due date', async ({ page, ui }) => {
      await page.goto('/bills');
      await page
        .getByRole('button', { name: /Add a bill|Add your first bill/ })
        .first()
        .click();
      const dialog = page.getByRole('dialog');
      await dialog.getByLabel('How often').selectOption('EVERY_N_MONTHS');

      await expect(dialog.getByLabel('Every', { exact: true })).toHaveValue('3');
      await expect(dialog.getByLabel('First due', { exact: true })).toBeVisible();
      await expect(dialog.getByLabel(/Day of the month/i)).toHaveCount(0);
      await expect(dialog.getByLabel(/Starts on/i)).toHaveCount(0);

      await ui.shot(`every-few-months-add-bill-${theme}`);
      expect(await ui.a11y(`the add-a-bill form, every few months, ${theme}`)).toBe(0);
      await ui.noOverflow();
      ui.noErrors();

      await dialog.getByLabel('How often').selectOption('IRREGULAR');
      await expect(dialog.getByText('No set date. Mark it paid when it comes.')).toBeVisible();
    });
  });
}
