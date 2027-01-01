import { mockApi } from '../../helpers/mock-api.js';
import { expect, test } from '../../helpers/ui-test.js';

/**
 * Save up for a bill (#212): `docs/features/save-up-bills.md`, "Screens". Both viewports (the two
 * projects) and both themes. `saveUp: true` is a server that offers it, with Car insurance saving
 * into Emergency Fund (`DEMO_SAVE_UP`); without it the page is as an older server sends it.
 *
 * The rules a redesign must not drop: the saving bill is listed **once**, in Saving up, in one
 * short line, "Saving $40.00/mo · $120.00 of $480.00", with **Set aside** until this month's share
 * is moved; the bill form shows **Save up for it** only for a schedule that allows it, and never
 * offers a card to save into.
 */
for (const theme of ['light', 'dark'] as const) {
  test.describe(`save up for a bill, ${theme} theme`, () => {
    test.beforeEach(async ({ page }) => {
      // The fixtures live in August 2026: the real clock would show another month.
      await page.clock.setFixedTime(new Date('2026-08-20T12:00:00Z'));
      await page.addInitScript((value) => localStorage.setItem('budget-owl.theme', value), theme);
    });

    test('lists the saving bill once, in one short line, and sets its share aside', async ({
      page,
      ui,
    }) => {
      await mockApi(page, { session: 'owner', saveUp: 'behind' });
      await page.goto('/bills');
      await expect(page.locator('html')).toHaveAttribute('data-theme', theme);

      const saving = page.getByRole('region', { name: 'Saving up' });
      const insurance = saving.getByRole('listitem').filter({ hasText: 'Car insurance' });
      await expect(insurance.getByText('Saving $40.00/mo · $120.00 of $480.00')).toBeVisible();
      await expect(insurance.getByText('$40.00 behind')).toBeVisible();
      const notDue = page.getByRole('region', { name: 'Not due this month' });
      await expect(notDue.getByText('Car insurance')).toHaveCount(0);

      await insurance.scrollIntoViewIfNeeded();
      await ui.shot(`save-up-budget-${theme}`);
      expect(await ui.a11y(`the Budget page with a bill saving up, ${theme}`)).toBe(0);
      await ui.noOverflow();

      await insurance.getByRole('button', { name: /Set aside/ }).click();
      const dialog = page.getByRole('dialog');
      await expect(dialog.getByLabel('Amount')).toHaveValue('40');
      const from = await dialog.getByLabel('From').locator('option').allTextContents();
      expect(from.map((one) => one.trim())).not.toContain('Travel Card');
      await ui.shot(`save-up-set-aside-${theme}`);
      expect(await ui.a11y(`the Set aside window, ${theme}`)).toBe(0);
      await dialog.getByRole('button', { name: 'Set aside' }).click();
      await expect(page.getByText('Set aside.', { exact: true })).toBeVisible();
      await expect(insurance.getByRole('button', { name: /Set aside/ })).toHaveCount(0);
      ui.noErrors();
    });

    test('the bill form offers Save up for it for a yearly bill, into an account that is not a card', async ({
      page,
      ui,
    }) => {
      await mockApi(page, { session: 'owner', saveUp: true });
      await page.goto('/bills');
      await page.getByRole('button', { name: 'Add a bill' }).first().click();
      const dialog = page.getByRole('dialog');
      await expect(dialog.getByRole('switch', { name: 'Save up for it' })).toHaveCount(0);
      await dialog.getByLabel('How often').selectOption('YEARLY');
      await dialog.getByRole('switch', { name: 'Save up for it' }).check();
      const into = await dialog.getByLabel('Into').locator('option').allTextContents();
      expect(into.map((one) => one.trim())).not.toContain('Travel Card');
      await dialog.getByLabel('Into').selectOption({ label: 'Emergency Fund' });
      await dialog.getByRole('switch', { name: 'Save up for it' }).scrollIntoViewIfNeeded();
      await ui.shot(`save-up-bill-form-${theme}`);
      expect(await ui.a11y(`the add-a-bill form with Save up for it, ${theme}`)).toBe(0);
      await ui.noOverflow();
      ui.noErrors();
    });

    test('an older server shows no Saving up and no switch', async ({ page, ui }) => {
      await mockApi(page, { session: 'owner' });
      await page.goto('/bills');
      await expect(page.getByRole('region', { name: 'Not due this month' })).toBeVisible();
      await expect(page.getByRole('region', { name: 'Saving up' })).toHaveCount(0);
      await page.getByRole('button', { name: 'Add a bill' }).first().click();
      const dialog = page.getByRole('dialog');
      await dialog.getByLabel('How often').selectOption('YEARLY');
      await expect(dialog.getByRole('switch', { name: 'Save up for it' })).toHaveCount(0);
      ui.noErrors();
    });
  });
}
