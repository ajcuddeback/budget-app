import { mockApi } from '../../helpers/mock-api.js';
import { expect, test, type Page } from '../../helpers/ui-test.js';

/**
 * Admin → Logs (docs/features/logs.md, ADR-0090), in a real browser.
 *
 * What a unit test cannot see: that a 900-character message with no space in it is clipped to one
 * line in the list and wraps inside the entry rather than pushing the page sideways; that an
 * exception summary reads as a block of its own; that the level controls of seven areas fit a
 * 390px phone; and that the empty state reads as "nothing happened" rather than a failure. Both
 * themes here, both viewports by the Playwright projects.
 */

const THEMES = ['light', 'dark'] as const;

/** The demo's "now": the fixture's lines are this morning's, and Debug ends this afternoon. */
const NOW = new Date('2026-08-20T12:00:00Z');

async function openLogs(page: Page): Promise<void> {
  // Ticks from NOW, rather than frozen, so the filters' short wait for typing still ends.
  await page.clock.install({ time: NOW });
  await page.goto('/admin');
  await page.getByRole('link', { name: 'Open Logs' }).click();
  await expect(page.getByRole('heading', { name: 'Logs', level: 1 })).toBeVisible();
}

for (const theme of THEMES) {
  test.describe(`Logs, ${theme} theme`, () => {
    test.beforeEach(async ({ page }) => {
      await page.addInitScript((mode) => localStorage.setItem('budget-owl.theme', mode), theme);
    });

    test('lists what the server did, newest first', async ({ page, ui }) => {
      await mockApi(page, { session: 'owner' });
      await openLogs(page);

      await expect(page.locator('html')).toHaveAttribute('data-theme', theme);
      await expect(page.getByText('Entries: 9')).toBeVisible();
      await expect(page.getByText(/bank sync link done runId=5d1e7a20/)).toBeVisible();
      await expect(page.getByText(/import refused rows=3 of 118/)).toBeVisible();

      await ui.shot(`logs-list-${theme}`);
      expect(await ui.a11y(`logs, list, ${theme}`)).toBe(0);
      await ui.noOverflow();
      ui.noErrors();
    });

    test('opens an entry, then everything from its run', async ({ page, ui }) => {
      await mockApi(page, { session: 'owner' });
      await openLogs(page);

      await page.getByRole('button', { name: /bank sync link failed/ }).click();
      const dialog = page.getByRole('dialog', { name: 'Log entry' });
      await expect(dialog).toBeVisible();
      await expect(dialog.getByText('Error details')).toBeVisible();
      await expect(dialog.getByText(/HttpTimeoutException/)).toBeVisible();
      await expect(
        dialog.getByText('com.budgetowl.bank.simplefin.SimpleFinClient', { exact: true }),
      ).toBeVisible();

      await ui.shot(`logs-entry-${theme}`);
      expect(await ui.a11y(`logs, entry, ${theme}`)).toBe(0);

      await dialog.getByRole('button', { name: 'Show everything from this request' }).click();
      await expect(dialog).toHaveCount(0);
      await expect(page.getByText('Showing one request')).toBeVisible();
      await expect(page.getByText('Entries: 3')).toBeVisible();
      await expect(page.getByLabel('Time')).toHaveValue('QUARTER');

      await ui.shot(`logs-one-request-${theme}`);
      expect(await ui.a11y(`logs, one request, ${theme}`)).toBe(0);

      await page.getByRole('button', { name: 'Clear' }).click();
      await expect(page.getByText('Entries: 9')).toBeVisible();
      await ui.noOverflow();
      ui.noErrors();
    });

    test('wraps a long message inside its entry', async ({ page, ui }) => {
      await mockApi(page, { session: 'owner' });
      await openLogs(page);

      await page.getByRole('button', { name: /import refused rows=3/ }).click();
      const dialog = page.getByRole('dialog', { name: 'Log entry' });
      await expect(dialog.getByText(/row46:DATE_OUT_OF_RANGE/)).toBeVisible();

      await ui.shot(`logs-entry-long-${theme}`);
      expect(await ui.a11y(`logs, long entry, ${theme}`)).toBe(0);
      ui.noErrors();
    });

    test('shows the log settings, with Bank sync at Debug for a while', async ({ page, ui }) => {
      await mockApi(page, { session: 'owner' });
      await openLogs(page);

      const card = page.getByRole('region', { name: 'Log settings' });
      await card.scrollIntoViewIfNeeded();
      await expect(card.getByText(/^Debug until .+, then back to normal$/)).toBeVisible();
      await expect(card.getByRole('button', { name: 'Back to normal' })).toHaveCount(1);
      await expect(card.getByLabel('Days')).toHaveValue('14');
      await expect(card.getByText('18,442')).toBeVisible();
      await expect(card.getByText('7.3 MB')).toBeVisible();

      // Turning another area up offers how long, from the server's choices.
      await card.getByLabel('Level: Imports').selectOption('DEBUG');
      await expect(
        card.getByRole('combobox', { name: 'For how long Imports' }).locator('option:checked'),
      ).toHaveText('24 hours');

      await ui.shot(`logs-settings-${theme}`);
      expect(await ui.a11y(`logs, settings, ${theme}`)).toBe(0);
      await ui.noOverflow();

      await card.getByLabel('Days').fill('30');
      await card.getByRole('button', { name: 'Save' }).click();
      await expect(card.getByText('Saved. Logs are kept for 30 days.')).toBeVisible();
      ui.noErrors();
    });

    test('lists the changes to logging, and offers nothing quieter than Info', async ({
      page,
      context,
      ui,
    }) => {
      const calls = await mockApi(page, { session: 'owner' });
      // What Spring's CookieCsrfTokenRepository issues on the first safe request.
      await context.addCookies([
        { name: 'XSRF-TOKEN', value: 'fixture-csrf-value', url: 'http://localhost:4200' },
      ]);
      await openLogs(page);

      const card = page.getByRole('region', { name: 'Log settings' });
      await expect(card.getByLabel('Level: The whole app').locator('option')).toHaveText([
        'Info',
        'Debug',
        'Trace',
      ]);
      const changes = card.getByRole('list', { name: 'Changes to logging' });
      await changes.scrollIntoViewIfNeeded();
      await expect(changes.getByRole('listitem')).toHaveCount(3);
      await expect(changes.getByRole('listitem').first()).toContainText('Bank sync set to Debug');
      await expect(changes.getByRole('listitem').first()).toContainText('You ·');
      await expect(changes.getByText('Downloaded as a text file')).toBeVisible();
      await expect(changes.getByText('Logs kept for 14 days')).toBeVisible();

      await ui.shot(`logs-changes-${theme}`);
      expect(await ui.a11y(`logs, changes, ${theme}`)).toBe(0);
      await ui.noOverflow();

      // A download is a change to logging too: it joins the top of the list.
      await page.getByRole('button', { name: 'JSON file' }).click();
      await expect(changes.getByRole('listitem').first()).toContainText(
        'Downloaded as a JSON file',
      );
      // The download records itself, so it is a POST carrying the CSRF token (ADR-0090).
      const exported = calls.filter((c) => c.path === '/api/admin/logs/export');
      expect(exported.map((c) => c.method)).toEqual(['POST']);
      expect(exported[0]?.headers?.['x-xsrf-token']).toBe('fixture-csrf-value');
      ui.noErrors();
    });

    test('says plainly when nothing was logged', async ({ page, ui }) => {
      await mockApi(page, { session: 'owner', logs: 'empty' });
      await openLogs(page);

      await expect(page.getByText('Nothing logged in this time.')).toBeVisible();
      await expect(page.getByText('None yet')).toBeVisible();
      await expect(page.getByText('No changes yet.')).toBeVisible();

      await ui.shot(`logs-empty-${theme}`);
      expect(await ui.a11y(`logs, empty, ${theme}`)).toBe(0);
      await ui.noOverflow();
      ui.noErrors();
    });
  });
}

test('a household owner who is not the administrator never reaches it', async ({ page }) => {
  await mockApi(page, { session: 'member' });
  await page.goto('/admin/logs');

  await expect(page.getByRole('heading', { name: 'Logs', level: 1 })).toHaveCount(0);
});
