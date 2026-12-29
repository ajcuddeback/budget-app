import { mockApi } from '../../helpers/mock-api.js';
import { expect, test } from '../../helpers/ui-test.js';
import { showAccountTab } from '../../helpers/account-menu.js';

/**
 * Card items, step 2 of `docs/features/money-flow.md`: a card's page, Pay from, and the viewer's
 * read-only view. The rules a redesign must not drop:
 *
 * - **What the card owes is shown against its limit**, and each unpaid item says how old it is.
 * - **Pay from ticks the oldest items the amount covers**, and after saving the page shows the
 *   payment with Undo.
 * - **A viewer sees every figure and no action.**
 */

const DEMO_NOW = new Date('2026-08-20T12:00:00Z');

for (const theme of ['light', 'dark'] as const) {
  test.describe(`cards, ${theme}`, () => {
    test.beforeEach(async ({ page }) => {
      await page.clock.setFixedTime(DEMO_NOW);
      if (theme === 'dark') {
        await page.addInitScript(() => localStorage.setItem('budget-owl.theme', 'dark'));
      }
    });

    test('a card’s page shows what it owes, its limit and its unpaid items', async ({
      page,
      ui,
    }) => {
      await mockApi(page, { session: 'owner' });
      await page.goto('/accounts');
      await showAccountTab(page, 'Travel Card');
      await page.getByRole('link', { name: 'Travel Card •8820' }).click();

      await expect(
        page.getByRole('heading', { name: 'Travel Card •8820', level: 1 }),
      ).toBeVisible();
      await expect(page.getByText('6% of your $5,000.00 limit')).toBeVisible();
      await expect(page.getByText('Unpaid 15 days')).toBeVisible();
      await ui.shot(`card-page-${theme}`);
      expect(await ui.a11y(`card page, ${theme}`)).toBe(0);
      ui.noErrors();
    });

    test('pay from ticks the oldest item and records the payment', async ({ page, ui }) => {
      await mockApi(page, { session: 'owner' });
      await page.goto('/accounts/acc-0003/card');
      await page.getByRole('button', { name: 'Pay from…' }).click();

      const dialog = page.getByRole('dialog', { name: 'Pay Travel Card' });
      await dialog.getByLabel('Pay from').selectOption({ label: 'Everyday Checking' });
      await dialog.getByLabel('Amount').fill('80');
      const boxes = dialog.getByRole('checkbox');
      await expect(boxes.nth(0)).toBeChecked();
      await expect(boxes.nth(1)).not.toBeChecked();
      await ui.shot(`card-pay-${theme}`);
      expect(await ui.a11y(`pay from, ${theme}`)).toBe(0);

      await dialog.getByRole('button', { name: 'Record payment' }).click();
      await expect(page.getByText('Payment of $80.00 recorded.')).toBeVisible();
      await expect(page.getByRole('button', { name: /Undo/ })).toBeVisible();
      await ui.shot(`card-paid-${theme}`);
      ui.noErrors();
    });

    test('a viewer reads the card and is offered nothing to do', async ({ page, ui }) => {
      await mockApi(page, { session: 'viewer' });
      await page.goto('/accounts/acc-0003/card');

      await expect(page.getByText('6% of your $5,000.00 limit')).toBeVisible();
      await expect(page.getByRole('button', { name: 'Pay from…' })).toHaveCount(0);
      await expect(page.getByRole('button', { name: 'Add to debt plan' })).toHaveCount(0);
      await ui.shot(`card-viewer-${theme}`);
      ui.noErrors();
    });
  });
}
