import { mockApi } from '../../helpers/mock-api.js';
import { expect, test } from '../../helpers/ui-test.js';

/**
 * Rules (#97, #196) and "Looks like a bill" (#98), `docs/features/rules.md`,
 * `transaction-rules.md` and `bills-and-income.md`. The rules a redesign must not drop:
 *
 * - **Every kind of rule is on one page**, under a header that says what it does, each with what
 *   it matched lately; a section with nothing in it is not drawn.
 * - **A rule that pays a bill says it records the payment**, and that it can pay a loan down.
 * - **With no rule of any kind, one empty state** says what rules are and how one is made.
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

      // Edit stays on the row; the rarer actions sit behind More actions, reachable by keyboard.
      await expect(first.locator('.rule-actions > button')).toHaveText(['Edit']);
      const more = first.locator('summary').filter({ hasText: 'More actions for' });
      await more.focus();
      await page.keyboard.press('Enter');
      const menu = first.locator('.rule-more-menu');
      await expect(menu.getByRole('button', { name: 'Apply to past rows' })).toBeVisible();
      await ui.shot(`rules-menu-${theme}`);
      expect(await ui.a11y(`rules, more actions, ${theme}`)).toBe(0);
      await page.keyboard.press('Escape');
      await expect(menu).toBeHidden();
      await expect(more).toBeFocused();

      await more.click();
      await menu.getByRole('button', { name: 'Apply to past rows' }).click();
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

    test('every kind of rule in one place, with what each matched lately', async ({ page, ui }) => {
      await mockApi(page, { session: 'owner', rules: 'demo', billMatches: 'demo' });
      await page.goto('/rules');

      const category = page.getByRole('region', { name: 'Give it a category' });
      await expect(category.locator('.rule').first()).toContainText(
        'Matched 4 rows in 90 days. Latest: Greenfield Market',
      );
      const bills = page.getByRole('region', { name: 'It pays a bill' });
      await expect(bills.locator('.rule')).toHaveCount(2);
      await expect(bills.locator('.rule').first()).toContainText(
        "Records the row as the bill's payment.",
      );
      await expect(
        bills.getByText('Can log the payment on Car loan too, paying it down.'),
      ).toBeVisible();
      const bank = page.getByRole('region', { name: 'Bank rows' });
      await expect(bank.getByText('PAYMENT THANK YOU')).toBeVisible();
      await ui.shot(`rules-all-${theme}`);
      expect(await ui.a11y(`rules, every kind, ${theme}`)).toBe(0);
      await ui.noOverflow();

      // A bill's name is changed through the bill's own names.
      await bills.locator('.rule').first().getByRole('button', { name: 'Edit' }).click();
      const dialog = page.getByRole('dialog', { name: 'How it shows on your statement' });
      await expect(dialog.getByLabel('Payee text')).toHaveValue('METRO MOBILE');
      await ui.shot(`rules-name-${theme}`);
      expect(await ui.a11y(`statement name form, ${theme}`)).toBe(0);
      await dialog.getByLabel('Payee text').fill('METRO MOBILE INC');
      await dialog.getByRole('button', { name: 'Save' }).click();
      await expect(page.getByText('Name saved.')).toBeVisible();
      await expect(bills.getByText('METRO MOBILE INC')).toBeVisible();

      // A remembered bank-row answer is taken back with Ask again, after asking.
      await bank.getByRole('button', { name: 'Ask again' }).click();
      await page
        .getByRole('dialog', { name: 'Ask about this row again?' })
        .getByRole('button', { name: 'Ask again' })
        .click();
      await expect(page.getByText('It will be matched, and asked about, again.')).toBeVisible();
      await expect(page.getByRole('region', { name: 'Bank rows' })).toHaveCount(0);
      ui.noErrors();
    });

    test('no rules of any kind', async ({ page, ui }) => {
      await mockApi(page, { session: 'owner', rules: 'empty' });
      await page.goto('/rules');

      await expect(page.getByRole('heading', { name: 'No rules yet' })).toBeVisible();
      await expect(page.locator('.rule')).toHaveCount(0);
      await expect(page.getByRole('button', { name: 'Add a rule' })).toBeVisible();
      await ui.shot(`rules-empty-${theme}`);
      expect(await ui.a11y(`rules, empty, ${theme}`)).toBe(0);
      await ui.noOverflow();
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

  await expect(page.locator('.rule')).toHaveCount(6);
  await expect(page.getByRole('button', { name: 'Add a rule' })).toHaveCount(0);
  await expect(page.getByRole('button', { name: 'Ask again' })).toHaveCount(0);
  await expect(page.locator('.rule-actions')).toHaveCount(0);
  await expect(page.locator('summary').filter({ hasText: 'More actions' })).toHaveCount(0);
  await ui.shot('rules-viewer');
  ui.noErrors();
});
