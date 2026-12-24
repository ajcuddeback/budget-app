import { mockApi } from '../../helpers/mock-api.js';
import { expect, test } from '../../helpers/ui-test.js';

/**
 * Admin → System health (docs/features/system-health.md, ADR-0070), in a real browser.
 *
 * What a unit test cannot see: that the cues read as gentle notes rather than alarms, that a page
 * of sizes and counts stays readable at phone width, and that "No backup record" says what is
 * missing without looking broken. Both themes here, both viewports by the Playwright projects.
 */

const THEMES = ['light', 'dark'] as const;

for (const theme of THEMES) {
  test.describe(`System health, ${theme} theme`, () => {
    test.beforeEach(async ({ page }) => {
      await page.addInitScript((mode) => localStorage.setItem('budget-owl.theme', mode), theme);
    });

    test('is reached from Admin, and a healthy server says so', async ({ page, ui }) => {
      await mockApi(page, { session: 'owner' });
      await page.goto('/admin');
      await page.getByRole('link', { name: 'Open System health' }).click();

      await expect(page.getByRole('heading', { name: 'System health', level: 1 })).toBeVisible();
      await expect(page.locator('html')).toHaveAttribute('data-theme', theme);
      await expect(page.getByText('Nothing needs a look right now.')).toBeVisible();
      await expect(page.getByRole('heading', { name: 'Backups' })).toBeVisible();
      await expect(page.getByText('48.2 MB')).toBeVisible();
      await expect(page.getByText('Live metal prices')).toBeVisible();
      // Read-only: the one control reads the page again.
      await expect(page.getByRole('main').getByRole('button')).toHaveCount(1);

      await ui.shot(`system-health-${theme}`);
      expect(await ui.a11y(`system health, healthy, ${theme}`)).toBe(0);
      await ui.noOverflow();
      ui.noErrors();
    });

    test('points gently at an old backup, a full disk and a failing job', async ({ page, ui }) => {
      await mockApi(page, { session: 'owner', health: 'attention' });
      await page.goto('/admin/health');

      const cues = page.getByRole('status').filter({ hasText: 'Worth a look' });
      await expect(cues).toBeVisible();
      await expect(cues).toContainText('The last backup is more than 2 days old.');
      await expect(cues).toContainText("The database's disk had less than 10% free");
      await expect(cues).toContainText('Net worth history did not finish its last run cleanly.');
      await expect(page.getByText('Partly failed')).toBeVisible();

      await ui.shot(`system-health-attention-${theme}`);
      expect(await ui.a11y(`system health, attention, ${theme}`)).toBe(0);
      await ui.noOverflow();
      ui.noErrors();
    });

    test("points at last night's failed backup at once, and says at which stage", async ({
      page,
      ui,
    }) => {
      await mockApi(page, { session: 'owner', health: 'failed' });
      await page.goto('/admin/health');

      const cues = page.getByRole('status').filter({ hasText: 'Worth a look' });
      await expect(cues).toContainText('The last backup failed at');
      await expect(page.getByText('Last attempt')).toBeVisible();
      await expect(page.getByText('The database could not be copied.')).toBeVisible();

      await ui.shot(`system-health-failed-${theme}`);
      expect(await ui.a11y(`system health, failed backup, ${theme}`)).toBe(0);
      await ui.noOverflow();
      ui.noErrors();
    });

    test('says "No backup record" on an install that never backed up', async ({ page, ui }) => {
      await mockApi(page, { session: 'owner', health: 'no-backup' });
      await page.goto('/admin/health');

      await expect(page.getByText('No backup record', { exact: true })).toBeVisible();
      await expect(page.getByText("The app can't see the database's disk")).toBeVisible();

      await ui.shot(`system-health-no-backup-${theme}`);
      expect(await ui.a11y(`system health, no backup, ${theme}`)).toBe(0);
      await ui.noOverflow();
      ui.noErrors();
    });
  });
}

test('a household owner who is not the administrator never reaches it', async ({ page }) => {
  await mockApi(page, { session: 'member' });
  await page.goto('/admin/health');

  await expect(page.getByRole('heading', { name: 'System health' })).toHaveCount(0);
});
