import type { Locator, Page } from '@playwright/test';
import { mockApi } from '../../helpers/mock-api.js';
import { expect, test } from '../../helpers/ui-test.js';
import { openAccountMenu } from '../../helpers/account-menu.js';

/**
 * The confirm dialog's two tones, as they render.
 *
 * Something that cannot be undone (removing a member) gets the outlined warning button. Something
 * reversible (archiving an account) gets the ordinary filled primary button. Spending the warning
 * colour on reversible actions teaches people to click through it. For a long time the component
 * took a `tone` and ignored it, so every confirm wore the warning outline, and no unit test
 * noticed because none looked at the page.
 *
 * Checked by what the button looks like (filled or not), not by its class. Both viewports run.
 * The dark theme gets its own pass because the two tones use different role tokens there.
 */

/** Whether the button has a solid fill: the primary button does, the warning outline does not. */
async function isFilled(button: Locator): Promise<boolean> {
  const background = await button.evaluate((el) => getComputedStyle(el).backgroundColor);
  return background !== 'rgba(0, 0, 0, 0)' && background !== 'transparent';
}

async function removeSam(page: Page): Promise<Locator> {
  await page.goto('/household');
  await page.getByRole('button', { name: /Remove\s+Sam Rivera/ }).click();
  const dialog = page.getByRole('dialog', { name: 'Remove Sam Rivera?' });
  await expect(dialog).toBeVisible();
  return dialog;
}

async function archiveChecking(page: Page): Promise<Locator> {
  await page.goto('/accounts');
  await openAccountMenu(page, 'Everyday Checking');
  await page.getByRole('button', { name: /Archive\s+Everyday Checking/ }).click();
  const dialog = page.getByRole('dialog', { name: 'Archive Everyday Checking?' });
  await expect(dialog).toBeVisible();
  return dialog;
}

for (const theme of ['light', 'dark'] as const) {
  test.describe(`the confirm dialog's tone, ${theme} theme`, () => {
    test.beforeEach(async ({ page }) => {
      await page.addInitScript((t) => localStorage.setItem('budget-owl.theme', t), theme);
      await mockApi(page, { session: 'owner' });
    });

    test('removing a member, which cannot be undone, wears the warning outline', async ({
      page,
      ui,
    }) => {
      const dialog = await removeSam(page);
      await expect(page.locator('html')).toHaveAttribute('data-theme', theme);

      expect(await isFilled(dialog.getByRole('button', { name: 'Remove' }))).toBe(false);
      await ui.shot(`confirm-destructive-${theme}`);
      expect(await ui.a11y(`confirm, destructive, ${theme}`)).toBe(0);
      await ui.noOverflow();
      ui.noErrors();
    });

    test('archiving an account, which can be undone, wears the ordinary button', async ({
      page,
      ui,
    }) => {
      const dialog = await archiveChecking(page);
      await expect(page.locator('html')).toHaveAttribute('data-theme', theme);

      expect(await isFilled(dialog.getByRole('button', { name: 'Archive' }))).toBe(true);
      await ui.shot(`confirm-ordinary-${theme}`);
      expect(await ui.a11y(`confirm, ordinary, ${theme}`)).toBe(0);
      await ui.noOverflow();
      ui.noErrors();
    });
  });
}
