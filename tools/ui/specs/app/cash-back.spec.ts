import { mockApi } from '../../helpers/mock-api.js';
import { mockBank } from '../../helpers/mock-bank.js';
import { expect, test } from '../../helpers/ui-test.js';

/**
 * Cash back on a card (#148, `docs/features/money-flow.md`, "Cash back"). The rules a redesign
 * must not drop:
 *
 * - **What the card earned this year and last is on its page**, and the reward rate's figure is
 *   labelled as an estimate that moves no money.
 * - **Record cash back says where it went**: a statement credit, or a deposit into an account.
 * - **The bank's row is offered first** when it is already there.
 * - **A viewer sees every figure and no action.**
 * - **Insights shows the total and each card.**
 */

const DEMO_NOW = new Date('2026-08-20T12:00:00Z');

for (const theme of ['light', 'dark'] as const) {
  test.describe(`cash back, ${theme}`, () => {
    test.beforeEach(async ({ page }) => {
      await page.clock.setFixedTime(DEMO_NOW);
      if (theme === 'dark') {
        await page.addInitScript(() => localStorage.setItem('budget-owl.theme', 'dark'));
      }
    });

    test('a card’s page shows its cash back, the rate and the estimate', async ({ page, ui }) => {
      await mockApi(page, { session: 'owner', cashBack: 'demo' });
      await page.goto('/accounts/acc-0003/card');

      const section = page.getByRole('region', { name: 'Cash back' });
      await expect(section.getByText('Earned in 2026')).toBeVisible();
      await expect(section.getByText('$74.68')).toBeVisible();
      await expect(section.getByText('$131.20')).toBeVisible();
      await expect(section.getByText('About $1.55 this month')).toBeVisible();
      await expect(section.getByText(/It moves no money/)).toBeVisible();
      await section.scrollIntoViewIfNeeded();
      await ui.shot(`cash-back-section-${theme}`);
      expect(await ui.a11y(`cash back section, ${theme}`)).toBe(0);
      await ui.noOverflow();
      ui.noErrors();
    });

    test('record a statement credit, then undo it', async ({ page, ui }) => {
      await mockApi(page, { session: 'owner', cashBack: 'demo' });
      await page.goto('/accounts/acc-0003/card');
      const section = page.getByRole('region', { name: 'Cash back' });
      await section.getByRole('button', { name: 'Record cash back' }).click();

      const dialog = page.getByRole('dialog', { name: 'Record cash back on Travel Card' });
      await dialog.getByLabel('Amount').fill('12.40');
      await expect(dialog.getByLabel('Statement credit on this card')).toBeChecked();
      await ui.shot(`cash-back-record-${theme}`);
      expect(await ui.a11y(`record cash back, ${theme}`)).toBe(0);
      await dialog.getByRole('button', { name: 'Record cash back' }).click();

      await expect(section.getByText('Cash back of $12.40 recorded.')).toBeVisible();
      await expect(section.getByText('$87.08')).toBeVisible();
      await section.getByRole('button', { name: /Undo/ }).first().click();
      const confirm = page.getByRole('dialog', { name: 'Undo this cash back?' });
      await expect(confirm).toContainText('removed from Travel Card');
      await ui.shot(`cash-back-undo-${theme}`);
      await confirm.getByRole('button', { name: 'Undo cash back' }).click();
      await expect(section.getByText('Cash back of $12.40 undone.')).toBeVisible();
      ui.noErrors();
    });

    test('a deposit offers the bank’s row first', async ({ page, ui }) => {
      await mockApi(page, { session: 'owner', cashBack: 'demo' });
      await mockBank(page);
      await page.goto('/accounts/acc-0003/card');
      await page
        .getByRole('region', { name: 'Cash back' })
        .getByRole('button', { name: 'Record cash back' })
        .click();

      const dialog = page.getByRole('dialog', { name: 'Record cash back on Travel Card' });
      await dialog.getByLabel('Amount').fill('50');
      await dialog.getByLabel('Deposit into an account').check();
      await dialog.getByLabel('Paid into').selectOption({ label: 'Everyday Checking' });
      const offer = dialog.locator('app-bank-row-offer');
      await expect(offer).toContainText('from the bank on');
      await expect(offer.getByRole('radio').first()).toBeChecked();
      await offer.scrollIntoViewIfNeeded();
      await ui.shot(`cash-back-bank-row-${theme}`);
      expect(await ui.a11y(`cash back bank row, ${theme}`)).toBe(0);
      await ui.noOverflow();
      ui.noErrors();
    });

    test('the reward rate is set from the section', async ({ page, ui }) => {
      await mockApi(page, { session: 'owner', cashBack: 'demo' });
      await page.goto('/accounts/acc-0003/card');
      const section = page.getByRole('region', { name: 'Cash back' });
      await section.getByRole('button', { name: 'Change reward rate' }).click();

      const dialog = page.getByRole('dialog', { name: 'Reward rate for Travel Card' });
      await expect(dialog.getByLabel('Cash back rate (%)')).toHaveValue('1.5');
      await dialog.getByLabel('Cash back rate (%)').fill('2');
      await ui.shot(`cash-back-rate-${theme}`);
      expect(await ui.a11y(`cash back rate, ${theme}`)).toBe(0);
      await dialog.getByRole('button', { name: 'Save rate' }).click();
      await expect(section.getByText('About $2.06 this month')).toBeVisible();
      ui.noErrors();
    });

    test('a viewer reads cash back and is offered nothing to do', async ({ page, ui }) => {
      await mockApi(page, { session: 'viewer', cashBack: 'demo' });
      await page.goto('/accounts/acc-0003/card');

      const section = page.getByRole('region', { name: 'Cash back' });
      await expect(section.getByText('$74.68')).toBeVisible();
      await expect(section.getByRole('button')).toHaveCount(0);
      ui.noErrors();
    });

    test('Insights shows cash back in total and per card', async ({ page, ui }) => {
      await mockApi(page, { session: 'owner', cashBack: 'demo' });
      await page.goto('/insights');

      const section = page.getByRole('region', { name: 'Cash back' });
      await expect(section.getByText('Earned in 2026')).toBeVisible();
      await expect(section.getByRole('link', { name: 'Travel Card' })).toBeVisible();
      await section.scrollIntoViewIfNeeded();
      await ui.shot(`cash-back-insights-${theme}`);
      expect(await ui.a11y(`cash back insights, ${theme}`)).toBe(0);
      await ui.noOverflow();
      ui.noErrors();
    });
  });
}
