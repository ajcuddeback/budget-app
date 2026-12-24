import { mockApi } from '../../helpers/mock-api.js';
import { expect, test } from '../../helpers/ui-test.js';

/**
 * Rules (#97) and "Looks like a bill" (#98), `docs/features/transaction-rules.md` and
 * `bills-and-income.md`. The rules a redesign must not drop:
 *
 * - **Rules are listed in the order they are tried**, each saying what it matches and does.
 * - **Apply to past rows is asked first**, with the count and the rows, and can be undone.
 * - **The import review shows what a rule will do**, with a tick to leave a row out.
 * - **A steady charge is offered as a bill and never added by itself.**
 * - **A viewer sees everything and no action.**
 */

const DEMO_NOW = new Date('2026-08-20T12:00:00Z');

for (const theme of ['light', 'dark'] as const) {
  test.describe(`rules, ${theme}`, () => {
    test.beforeEach(async ({ page }) => {
      await page.clock.setFixedTime(DEMO_NOW);
      if (theme === 'dark') {
        await page.addInitScript(() => localStorage.setItem('budget-owl.theme', 'dark'));
      }
    });

    test('the rules, in order, and Apply to past rows with Undo', async ({ page, ui }) => {
      await mockApi(page, { session: 'owner', rules: 'demo' });
      await page.goto('/rules');

      const first = page.locator('.rule').first();
      await expect(first).toContainText('Payee contains');
      await expect(first).toContainText('Files under Groceries');
      await ui.shot(`rules-${theme}`);
      expect(await ui.a11y(`rules, ${theme}`)).toBe(0);
      await ui.noOverflow();

      await first.getByRole('button', { name: 'Apply to past rows' }).click();
      const dialog = page.getByRole('dialog', { name: 'Apply to past rows?' });
      await expect(dialog.getByText('GREENFIELD #22')).toBeVisible();
      await ui.shot(`rules-apply-${theme}`);
      expect(await ui.a11y(`apply to past rows, ${theme}`)).toBe(0);
      await dialog.getByRole('button', { name: 'File them' }).click();

      await expect(page.getByText('Past rows filed: 3.')).toBeVisible();
      await page.getByRole('status').getByRole('button', { name: 'Undo' }).click();
      await expect(page.getByText('Put back: 3.')).toBeVisible();
      ui.noErrors();
    });

    test('the rule form', async ({ page, ui }) => {
      await mockApi(page, { session: 'owner', rules: 'demo' });
      await page.goto('/rules');
      await page.getByRole('button', { name: 'Add a rule' }).click();

      const dialog = page.getByRole('dialog', { name: 'Add a rule' });
      await dialog.getByLabel('Payee text').fill('KROGER');
      await dialog.getByRole('button', { name: 'Save' }).click();
      await expect(dialog.getByText('Choose a category, a new payee name, or both.')).toBeVisible();
      await ui.shot(`rules-form-${theme}`);
      expect(await ui.a11y(`rule form, ${theme}`)).toBe(0);
      ui.noErrors();
    });

    test('Looks like a bill on Budget', async ({ page, ui }) => {
      await mockApi(page, { session: 'owner', rules: 'demo' });
      await page.goto('/bills');

      const card = page.getByRole('region', { name: 'Looks like a bill' });
      await expect(card.getByText('STREAMFLIX.COM')).toBeVisible();
      await card.scrollIntoViewIfNeeded();
      await ui.shot(`bill-suggestions-${theme}`);
      expect(await ui.a11y(`looks like a bill, ${theme}`)).toBe(0);
      await ui.noOverflow();

      await card.getByRole('button', { name: 'Not a bill' }).first().click();
      await expect(card.getByText("STREAMFLIX.COM won't be suggested again.")).toBeVisible();
      ui.noErrors();
    });
  });
}

test('a viewer sees the rules and no action', async ({ page, ui }) => {
  await page.clock.setFixedTime(DEMO_NOW);
  await mockApi(page, { session: 'viewer', rules: 'demo' });
  await page.goto('/rules');

  await expect(page.locator('.rule')).toHaveCount(3);
  await expect(page.getByRole('button', { name: 'Add a rule' })).toHaveCount(0);
  await expect(page.locator('.rule-actions')).toHaveCount(0);
  await ui.shot('rules-viewer');
  ui.noErrors();
});
