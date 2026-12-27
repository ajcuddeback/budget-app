import { expect, test } from '../../helpers/doc-capture.js';
import { mockApi } from '../../helpers/mock-api.js';
import { openOptionalFeatures } from '../../helpers/nav.js';

/**
 * Screens for "Get reminders on your phone" (docs/features/notifications.md, ADR-0074).
 *
 * Everything renders from tools/ui/fixtures/demo-data.ts (ADR-0013). The destination typed in is
 * an example host; the screen shows only that host, never a topic or a token.
 */

test.beforeEach(async ({ page }) => {
  await page.setViewportSize({ width: 1280, height: 720 });
});

test('@doc Notifications: the administrator turns them on', async ({ page, doc }) => {
  doc.guide('get-reminders-on-your-phone');
  const section = page.locator('section[aria-labelledby="admin-notifications-heading"]');
  await mockApi(page, {
    session: 'owner',
    adminSettings: { notificationsEnabled: false, notificationsLanHosts: ['ntfy.lan'] },
  });
  await page.goto('/admin');
  await openOptionalFeatures(page);
  const turnOn = section.getByRole('button', { name: 'Turn on notifications' });
  await expect(turnOn).toBeVisible();
  await doc.capture(
    'admin',
    'Notifications under Optional features on the Admin tab: off, what is sent and to whom, a Turn on notifications button, and the list of servers on your own network, with ntfy.lan on it.',
    { focus: section },
  );
});

test('@doc Notifications: a member sets up ntfy', async ({ page, doc }) => {
  doc.guide('get-reminders-on-your-phone');
  await mockApi(page, { session: 'owner' });
  await page.goto('/preferences/notifications');
  await expect(page.getByRole('heading', { name: 'Notifications', level: 1 })).toBeVisible();
  const section = page.locator('section[aria-label="Notifications"]');
  await expect(section).toBeVisible();
  await section.getByLabel('ntfy server', { exact: true }).fill('https://ntfy.example.org');
  await section.getByLabel('Topic').fill('rivera-budget-7f3k');
  const save = section.getByRole('button', { name: 'Save where to send' });
  await doc.capture(
    'form',
    'The Notifications page in Settings with An ntfy server chosen, the server and topic filled in, the token left blank, and Save where to send.',
    { focus: section, highlight: save, step: 1 },
  );

  await save.click();
  await expect(section.getByText('Sending to ntfy at ntfy.example.org.')).toBeVisible();
  const test = section.getByRole('button', { name: 'Send a test' });
  await test.click();
  await expect(section.getByText('Test sent. Check your phone or your webhook.')).toBeVisible();
  await doc.capture(
    'saved',
    'The saved destination shown by its host only, a Test sent note, the Send a test, Change and Remove buttons, and the alerts to choose.',
    { focus: section, highlight: test, step: 2 },
  );
});

test('@doc Notifications: a destination that is failing', async ({ page, doc }) => {
  doc.guide('get-reminders-on-your-phone');
  await mockApi(page, { session: 'owner', notifications: 'failing' });
  await page.goto('/preferences/notifications');
  const failing = page.locator('[data-testid="notifications-failing"]');
  await expect(failing).toBeVisible();
  await doc.capture(
    'failing',
    'A note saying the last try did not arrive because the server said no (HTTP 401), and when it is tried again.',
    { focus: failing },
  );
});
