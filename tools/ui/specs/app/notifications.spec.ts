import { mockApi } from '../../helpers/mock-api.js';
import { expect, test } from '../../helpers/ui-test.js';
import { openOptionalFeatures } from '../../helpers/nav.js';

/** Notifications in Settings and Admin (docs/features/notifications.md, ADR-0074). */
test.describe('notifications', () => {
  test('a member sets up ntfy, and the saved destination shows only its host', async ({
    page,
    ui,
  }) => {
    const calls = await mockApi(page, { session: 'member' });
    await page.goto('/preferences/notifications');

    await expect(page.getByRole('heading', { name: 'Notifications', level: 1 })).toBeVisible();
    await expect(page.getByText('The public ntfy.sh can read what is sent to it.')).toBeVisible();
    await ui.shot('notifications-unset');
    expect(await ui.a11y('notifications, unset')).toBe(0);

    await page.getByLabel('ntfy server', { exact: true }).fill('https://ntfy.example.org');
    await page.getByLabel('Topic').fill('our-budget-7f3k');
    await page.getByLabel('Access token (optional)').fill('tk_example');
    await page.getByRole('button', { name: 'Save where to send' }).click();

    await expect(page.getByText('Sending to ntfy at ntfy.example.org. Token saved.')).toBeVisible();
    const put = calls.find((c) => c.method === 'PUT' && c.path.endsWith('/destination'));
    expect(put?.body).toEqual({
      kind: 'NTFY',
      serverUrl: 'https://ntfy.example.org',
      topic: 'our-budget-7f3k',
      token: 'tk_example',
    });
    await expect(page.getByText('our-budget-7f3k')).toHaveCount(0);
    await ui.shot('notifications-saved');
    expect(await ui.a11y('notifications, saved')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('a test is sent, and a failing destination says why', async ({ page, ui }) => {
    await mockApi(page, { session: 'owner', notifications: 'failing' });
    await page.goto('/preferences/notifications');

    await expect(page.getByText('The server said no (HTTP 401).')).toBeVisible();
    await ui.shot('notifications-failing');
    await page.getByRole('button', { name: 'Send a test' }).click();
    await expect(page.getByText('Test sent. Check your phone or your webhook.')).toBeVisible();
    await ui.noOverflow();
    ui.noErrors();
  });

  test('switched off by the administrator, the section says so', async ({ page, ui }) => {
    await mockApi(page, { session: 'viewer', notifications: 'off' });
    await page.goto('/preferences/notifications');

    await expect(
      page.getByText('Your administrator has not turned notifications on.'),
    ).toBeVisible();
    await ui.shot('notifications-off');
  });

  test('the administrator sees what is sent and both switches', async ({ page, ui }) => {
    await mockApi(page, {
      session: 'owner',
      adminSettings: { notificationsEnabled: false },
    });
    await page.goto('/admin');
    await openOptionalFeatures(page);

    const section = page.locator('section[aria-labelledby="admin-notifications-heading"]');
    await expect(section.getByText('Off. This server sends no notifications.')).toBeVisible();
    await section.getByRole('button', { name: 'Turn on notifications' }).click();
    await expect(
      section.getByText('On. Members can send alerts to their own ntfy server or webhook.'),
    ).toBeVisible();
    await expect(section.getByText('None listed.')).toBeVisible();
    await section.getByLabel('Address on your network').fill('ntfy.lan');
    await section.getByRole('button', { name: 'Add' }).click();
    await expect(section.getByRole('button', { name: 'Remove ntfy.lan' })).toBeVisible();
    await ui.shot('admin-notifications');
    expect(await ui.a11y('admin, notifications')).toBe(0);
    ui.noErrors();
  });
});

test.describe('notifications, in the dark theme', () => {
  test('a saved destination and its alerts read in the dark', async ({ page, ui }) => {
    await page.addInitScript(() => localStorage.setItem('budget-owl.theme', 'dark'));
    await mockApi(page, { session: 'owner', notifications: 'failing' });
    await page.goto('/preferences/notifications');

    await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');
    await expect(page.getByText('The server said no (HTTP 401).')).toBeVisible();
    await ui.shot('notifications-dark');
    expect(await ui.a11y('notifications, dark')).toBe(0);
  });
});
