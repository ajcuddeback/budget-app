import { mockApi } from '../../helpers/mock-api.js';
import { expect, test } from '../../helpers/ui-test.js';

/**
 * A bill matched by how it shows on the statement (#163, ADR-0083,
 * `docs/features/bills-and-income.md`, "How it shows on your statement"). The rules a redesign must
 * not drop:
 *
 * - **The bill form shows one text box**; the match kind and an account are behind More options.
 * - **What was marked on its own is one quiet line on Home**, with Review and Undo.
 * - **What is not certain is one item in the one Needs you list**, never its own card.
 * - **A viewer sees everything and no action.**
 */

const DEMO_NOW = new Date('2026-08-20T12:00:00Z');

const billNamed = (page: import('@playwright/test').Page, name: string) =>
  page
    .getByRole('region', { name: 'Your bills' })
    .getByRole('listitem')
    .filter({ has: page.getByText(name, { exact: true }) })
    .first();

for (const theme of ['light', 'dark'] as const) {
  test.describe(`statement names, ${theme}`, () => {
    test.beforeEach(async ({ page }) => {
      await page.clock.setFixedTime(DEMO_NOW);
      if (theme === 'dark') {
        await page.addInitScript(() => localStorage.setItem('budget-owl.theme', 'dark'));
      }
    });

    test('the bill form: how it shows on your statement, with a preview', async ({ page, ui }) => {
      await mockApi(page, { session: 'owner', billMatches: 'demo' });
      await page.goto('/bills?period=2026-08');
      await page.getByRole('button', { name: /^Paid \(/ }).click();
      await billNamed(page, 'Phone').getByRole('button', { name: 'Edit' }).click();

      const dialog = page.getByRole('dialog', { name: 'Edit bill' });
      const field = dialog.getByLabel('How it shows on your statement');
      await expect(field).toHaveValue('METRO MOBILE');
      await expect(dialog.getByText('Matches 3 recent rows, like METRO MOBILE 0715')).toBeVisible();
      await field.scrollIntoViewIfNeeded();
      await ui.shot(`bill-statement-name-${theme}`);
      expect(await ui.a11y(`bill form statement name, ${theme}`)).toBe(0);

      await dialog.getByText('More options').click();
      await expect(dialog.getByLabel('Match when the name').first()).toHaveValue('CONTAINS');
      await ui.shot(`bill-statement-name-more-${theme}`);
      await ui.noOverflow();
      ui.noErrors();
    });

    test("Home's one line for what was marked, and Review with Undo", async ({ page, ui }) => {
      await mockApi(page, { session: 'owner', billMatches: 'demo' });
      await page.goto('/home');

      const line = page.getByText('Budget Owl marked 2 bills paid');
      await expect(line).toBeVisible();
      await ui.shot(`home-bill-marks-${theme}`);
      expect(await ui.a11y(`home with bill marks, ${theme}`)).toBe(0);
      await ui.noOverflow();

      await page.getByRole('button', { name: 'Review' }).click();
      const dialog = page.getByRole('dialog', { name: 'Marked paid for you' });
      await expect(
        dialog.getByText('Marked Rent paid: $1,450.00 from Everyday Checking on Aug 3, 2026'),
      ).toBeVisible();
      await ui.shot(`home-bill-marks-review-${theme}`);
      expect(await ui.a11y(`bill marks review, ${theme}`)).toBe(0);

      await dialog.getByRole('button', { name: 'Undo Rent' }).click();
      await expect(dialog.getByText('Marked Rent paid')).toHaveCount(0);
      await dialog.getByRole('button', { name: 'Done' }).click();
      await expect(line).toHaveCount(0);
      ui.noErrors();
    });

    test('a bill question in Needs you, answered in one tap', async ({ page, ui }) => {
      await mockApi(page, { session: 'owner', billMatches: 'demo' });
      await page.goto('/check-in');

      const ask = page.getByRole('listitem').filter({ hasText: 'Phone: $184.60 on Aug 19, 2026' });
      await expect(ask).toBeVisible();
      await expect(ask.getByText('Usually $98.00–$142.00. Is it this bill?')).toBeVisible();
      await ask.scrollIntoViewIfNeeded();
      await ui.shot(`check-in-bill-question-${theme}`);
      expect(await ui.a11y(`bill question, ${theme}`)).toBe(0);
      await ui.noOverflow();

      await ask.getByRole('button', { name: 'Mark paid' }).click();
      await expect(page.getByText('Phone: $184.60 on Aug 19, 2026')).toHaveCount(0);
      ui.noErrors();
    });
  });
}

test('a viewer reads the line and the question and has no action', async ({ page, ui }) => {
  await page.clock.setFixedTime(DEMO_NOW);
  await mockApi(page, { session: 'viewer', billMatches: 'demo' });
  await page.goto('/check-in');

  const ask = page.getByRole('listitem').filter({ hasText: 'Phone: $184.60 on Aug 19, 2026' });
  await expect(ask).toBeVisible();
  await expect(ask.getByRole('button')).toHaveCount(0);
  ui.noErrors();
});
