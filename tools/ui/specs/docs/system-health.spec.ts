import { expect, test } from '../../helpers/doc-capture.js';
import { mockApi } from '../../helpers/mock-api.js';

/**
 * Screens for "Check your server's health" (docs/features/system-health.md, ADR-0070).
 *
 * Everything renders from tools/ui/fixtures/demo-data.ts (ADR-0013): sizes, counts and times
 * that are fixtures, and no host, path or secret anywhere, because the page has none to show.
 */

test.beforeEach(async ({ page }) => {
  await page.setViewportSize({ width: 1280, height: 720 });
});

test('@doc System health: a healthy server', async ({ page, doc }) => {
  doc.guide('check-your-servers-health');
  await page.goto('/admin');
  const open = page.getByRole('link', { name: /System health/ });
  await expect(open).toHaveAttribute('href', '/admin/health');
  await expect(open).toContainText('Healthy');
  await doc.capture(
    'admin-card',
    'The Admin tab, with the System health tile at the top ringed: it says Healthy, beside Last backup and Version.',
    {
      // Ringed at viewport size: a crop to the tiles cuts the ring and its badge in half.
      highlight: open,
      step: 2,
    },
  );

  await open.click();
  await expect(page.getByRole('heading', { name: 'System health', level: 1 })).toBeVisible();
  await doc.capture(
    'page',
    'The whole System health page: nothing needs a look, then Server, Backups, Database and Background jobs.',
    { fullPage: true },
  );
  await doc.capture(
    'backups',
    'The Backups block: when the last backup finished, its size, that it is encrypted, and how much disk space was free.',
    { focus: page.locator('section[aria-labelledby="health-backup-heading"]') },
  );
  await doc.capture(
    'jobs',
    'The Background jobs block: each job, how often it runs, when it last ran, and Worked or Off.',
    { focus: page.locator('section[aria-labelledby="health-jobs-heading"]') },
  );
});

test('@doc System health: something worth a look', async ({ page, doc }) => {
  doc.guide('check-your-servers-health');
  await mockApi(page, { session: 'owner', health: 'attention' });
  await page.goto('/admin/health');
  const cues = page.getByRole('status').filter({ hasText: 'Worth a look' });
  await expect(cues).toBeVisible();
  await doc.capture(
    'worth-a-look',
    'A Worth a look note: the last backup is more than 2 days old, the database disk is nearly full, and net worth history did not finish its last run.',
    { focus: cues },
  );
});

test('@doc System health: no backup record', async ({ page, doc }) => {
  doc.guide('check-your-servers-health');
  await mockApi(page, { session: 'owner', health: 'no-backup' });
  await page.goto('/admin/health');
  await expect(page.getByText('No backup record', { exact: true })).toBeVisible();
  await doc.capture(
    'no-backup',
    'The Backups block saying No backup record, and that disk space shows after a backup.',
    { focus: page.locator('section[aria-labelledby="health-backup-heading"]') },
  );
});

test('@doc System health: a backup that failed', async ({ page, doc }) => {
  doc.guide('check-your-servers-health');
  await mockApi(page, { session: 'owner', health: 'failed' });
  await page.goto('/admin/health');
  const cues = page.getByRole('status').filter({ hasText: 'Worth a look' });
  await expect(cues).toBeVisible();
  await doc.capture(
    'failed',
    'A Worth a look note saying the last backup failed and when, and the Backups block naming the last attempt and why it stopped.',
    {
      focus: page.locator('main'),
    },
  );
});
