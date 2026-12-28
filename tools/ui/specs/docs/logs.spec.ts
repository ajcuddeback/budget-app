import { expect, test } from '../../helpers/doc-capture.js';

/**
 * Screens for "Read your server's logs" (docs/features/logs.md, ADR-0090).
 *
 * Everything renders from tools/ui/fixtures/demo-data.ts (ADR-0013): DEMO_LOG_ENTRIES, a morning
 * of lines with no name, email, amount or payee in any of them, and DEMO_LOG_SETTINGS, with Bank
 * sync turned up to Debug for a while.
 */

test.beforeEach(async ({ page }) => {
  await page.setViewportSize({ width: 1280, height: 720 });
});

test('@doc Logs: find, open and download', async ({ page, doc }) => {
  doc.guide('read-your-servers-logs');
  await page.goto('/admin');
  const open = page.getByRole('link', { name: 'Open Logs' });
  await expect(open).toBeVisible();
  await doc.capture('admin-card', 'The Logs card on the Admin screen, with an Open Logs button.', {
    focus: page.locator('section[aria-labelledby="admin-logs-heading"]'),
    highlight: open,
    step: 1,
  });

  await open.click();
  await expect(page.getByRole('heading', { name: 'Logs', level: 1 })).toBeVisible();
  await expect(page.getByText('Entries: 9')).toBeVisible();
  await doc.capture(
    'page',
    'The whole Logs page: Filters, the list of entries newest first, Download, and Log settings.',
    { fullPage: true },
  );

  await page.getByLabel('Level', { exact: true }).selectOption({ label: 'Warnings and errors' });
  await page.getByLabel('Area', { exact: true }).selectOption({ label: 'Bank sync' });
  await expect(page.getByText('Entries: 1')).toBeVisible();
  await page.getByRole('heading', { name: 'Filters' }).evaluate((h) =>
    h.closest('section')?.scrollIntoView({ block: 'start' }),
  );
  await doc.capture(
    'filtered',
    'Filters set to Last 14 days, Warnings and errors, and Bank sync, leaving one warning in the list.',
    { highlight: page.locator('app-log-filters form'), step: 2 },
  );

  await page.getByRole('button', { name: /bank sync link failed/ }).click();
  const dialog = page.getByRole('dialog');
  await expect(dialog.getByText('Error details')).toBeVisible();
  const showRequest = dialog.getByRole('button', { name: 'Show everything from this request' });
  await doc.capture(
    'entry',
    'One log entry: the message, Error details, then Time, Level, Area, Logger, Thread and Request id, with Show everything from this request and Close.',
    { focus: dialog, highlight: showRequest, step: 3 },
  );

  await showRequest.click();
  await expect(page.getByText('Showing one request')).toBeVisible();
  await expect(page.getByText('Entries: 3')).toBeVisible();
  await page.getByRole('heading', { name: 'Filters' }).evaluate((h) =>
    h.closest('section')?.scrollIntoView({ block: 'start' }),
  );
  await doc.capture(
    'one-request',
    'Showing one request, with a Clear button: the three lines of one bank sync run, and the filters back to Everything and All areas.',
    { highlight: page.locator('app-log-filters .chip'), step: 4 },
  );

  const download = page.locator('section[aria-labelledby="logs-download-heading"]');
  await download.scrollIntoViewIfNeeded();
  await doc.capture(
    'download',
    'The Download card: Downloads what the filters show, up to 5,000 entries, with Text file and JSON file buttons.',
    { focus: download, highlight: download.getByRole('button', { name: 'Text file' }), step: 5 },
  );
});

test('@doc Logs: more detail, how long logs are kept, and storage', async ({ page, doc }) => {
  doc.guide('read-your-servers-logs');
  await page.goto('/admin/logs');
  const settings = page.locator('section[aria-labelledby="logs-settings-heading"]');
  await expect(settings.getByText('Entries stored')).toBeVisible();

  const imports = settings.getByRole('group', { name: 'Imports' });
  await imports.getByLabel('Level: Imports').selectOption({ label: 'Debug' });
  await expect(imports.getByRole('button', { name: 'Apply' })).toBeVisible();
  // The ring is drawn where the row is on screen, so the card is scrolled to first.
  await settings.evaluate((card) => card.scrollIntoView({ block: 'start' }));
  await doc.capture(
    'detail',
    'The Detail block: Bank sync at Debug until a time, then back to normal, and Imports with Debug chosen, 24 hours and an Apply button.',
    { focus: settings, highlight: imports, step: 6 },
  );

  await imports.getByRole('button', { name: 'Apply' }).click();
  await expect(settings.getByText('Saved.', { exact: true })).toBeVisible();

  const retention = page.locator('section[aria-labelledby="logs-retention-heading"]');
  await retention.getByLabel('Days').fill('30');
  await retention.getByRole('button', { name: 'Save' }).click();
  await expect(retention.getByText('Saved. Logs are kept for 30 days.')).toBeVisible();
  await doc.capture(
    'keep-and-storage',
    'Keep logs for 30 days, saved, then Storage: entries stored, the oldest entry, the space used and the most entries kept.',
    {
      focus: settings,
      highlight: retention,
      step: 7,
    },
  );
});
