import { mockApi } from '../../helpers/mock-api.js';
import { expect, test } from '../../helpers/ui-test.js';
import { showAccountTab } from '../../helpers/account-menu.js';

/**
 * Credit limits and usage (#64, #31 parts 1–2): the rules a redesign must not drop.
 *
 * - **A card with a limit shows its available credit and a meter**, and the household's note for
 *   the level it has reached — in words, never colour alone.
 * - **The accounts list shows each card's usage**, and the household's figure when two or more
 *   cards make it, in their own currency.
 * - **The household moves the thresholds**; a viewer reads them and is offered nothing.
 */

const DEMO_NOW = new Date('2026-08-20T12:00:00Z');

for (const theme of ['light', 'dark'] as const) {
  test.describe(`card usage, ${theme}`, () => {
    test.beforeEach(async ({ page }) => {
      await page.clock.setFixedTime(DEMO_NOW);
      if (theme === 'dark') {
        await page.addInitScript(() => localStorage.setItem('budget-owl.theme', 'dark'));
      }
    });

    test('a card’s page shows what is available and a meter, with no note at 6%', async ({
      page,
      ui,
    }) => {
      await mockApi(page, { session: 'owner', cardUsage: 'demo' });
      await page.goto('/accounts/acc-0003/card');

      await expect(page.getByText('$4,681.56 available')).toBeVisible();
      const meter = page.getByRole('meter', { name: 'Credit used' });
      await expect(meter).toHaveAttribute('aria-valuenow', '6');
      await expect(page.getByText('Notes above 30%, 50% and 90% of a limit.')).toBeVisible();
      await ui.shot(`card-usage-${theme}`);
      expect(await ui.a11y(`card usage, ${theme}`)).toBe(0);
      ui.noErrors();
    });

    test('a card past 90% says so in words, and the list shows the household’s figure', async ({
      page,
      ui,
    }) => {
      await mockApi(page, { session: 'owner', cardUsage: 'full', payACard: 'demo' });
      await page.goto('/accounts/acc-0003/card');

      await expect(page.getByText('Over 90% used. This is close to the limit.')).toBeVisible();
      await expect(page.getByText('$281.56 available')).toBeVisible();
      await ui.shot(`card-usage-high-${theme}`);
      expect(await ui.a11y(`card usage high, ${theme}`)).toBe(0);

      await page.goto('/accounts');
      await showAccountTab(page, 'Travel Card');
      await expect(page.getByRole('meter', { name: 'Travel Card: credit used' })).toBeVisible();
      await expect(page.getByRole('meter', { name: 'Amex Gold: credit used' })).toBeVisible();
      await expect(
        page.getByText('Cards with a limit: 83% used of $6,000.00, $1,031.56 available'),
      ).toBeVisible();
      await ui.shot(`accounts-usage-${theme}`);
      expect(await ui.a11y(`accounts usage, ${theme}`)).toBe(0);
      await ui.noOverflow();
      ui.noErrors();
    });

    test('the household moves the usage notes, and the page follows', async ({ page, ui }) => {
      await mockApi(page, { session: 'owner', cardUsage: 'demo' });
      await page.goto('/accounts/acc-0003/card');
      await page.getByRole('button', { name: 'Usage notes' }).click();

      const dialog = page.getByRole('dialog', { name: 'When to note card usage' });
      await dialog.getByLabel('Gentle note above (%)').fill('5');
      await dialog.getByLabel('Warning above (%)', { exact: true }).fill('10');
      await dialog.getByLabel('Strong warning above (%)').fill('20');
      await ui.shot(`card-usage-notes-${theme}`);
      expect(await ui.a11y(`usage notes, ${theme}`)).toBe(0);
      await dialog.getByRole('button', { name: 'Save' }).click();

      await expect(page.getByText('Usage notes saved.')).toBeVisible();
      await expect(
        page.getByText('Over 5% used. Keeping it lower can help your credit score.'),
      ).toBeVisible();
      await expect(page.getByText('Notes above 5%, 10% and 20% of a limit.')).toBeVisible();
      await ui.shot(`card-usage-noted-${theme}`);
      ui.noErrors();
    });

    test('out of order, the notes are refused naming the field', async ({ page }) => {
      await mockApi(page, { session: 'owner', cardUsage: 'demo' });
      await page.goto('/accounts/acc-0003/card');
      await page.getByRole('button', { name: 'Usage notes' }).click();

      const dialog = page.getByRole('dialog', { name: 'When to note card usage' });
      await dialog.getByLabel('Warning above (%)', { exact: true }).fill('20');
      await dialog.getByRole('button', { name: 'Save' }).click();

      await expect(
        dialog.getByText('Each level must be higher than the one before it.').first(),
      ).toBeVisible();
    });

    test('a viewer reads the usage and is offered no notes to move', async ({ page, ui }) => {
      await mockApi(page, { session: 'viewer', cardUsage: 'demo' });
      await page.goto('/accounts/acc-0003/card');

      await expect(page.getByText('$4,681.56 available')).toBeVisible();
      await expect(page.getByRole('button', { name: 'Usage notes' })).toHaveCount(0);
      ui.noErrors();
    });

    test('a server a release behind shows the card as it was', async ({ page, ui }) => {
      await mockApi(page, { session: 'owner' });
      await page.goto('/accounts/acc-0003/card');

      await expect(page.getByText('6% of your $5,000.00 limit')).toBeVisible();
      await expect(page.getByRole('meter')).toHaveCount(0);
      ui.noErrors();
    });
  });
}
