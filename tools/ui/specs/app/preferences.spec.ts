import { mockApi } from '../../helpers/mock-api.js';
import { expect, test } from '../../helpers/ui-test.js';

test.describe('own preferences', () => {
  test('chooses a display currency and a locale, and saves them', async ({ page, ui }) => {
    const calls = await mockApi(page, { session: 'owner' });
    await page.goto('/preferences');

    await expect(page.getByRole('heading', { name: 'Settings', level: 1 })).toBeVisible();
    await expect(page.getByRole('heading', { name: 'Look and language' })).toBeVisible();
    await ui.shot('preferences-default');
    expect(await ui.a11y('preferences, default')).toBe(0);

    // Each choice saves as it is made; there is no Save button to forget.
    await expect(page.getByRole('button', { name: 'Save', exact: true })).toHaveCount(0);
    await page.getByLabel('Show amounts in').selectOption('EUR');
    await page.getByLabel('Language', { exact: true }).selectOption('de-DE');

    await expect(page.getByText('Preferences saved.')).toBeVisible();
    await expect
      .poll(
        () =>
          calls.filter((c) => c.method === 'PATCH' && c.path.endsWith('/members/me')).at(-1)?.body,
      )
      .toEqual({ displayCurrency: 'EUR', locale: 'de-DE' });
    await ui.shot('preferences-saved');
    await ui.noOverflow();
    ui.noErrors();
  });

  test('"follow the default" is sent as null, which is a meaning rather than a gap', async ({
    page,
  }) => {
    const calls = await mockApi(page, { session: 'member' });
    await page.goto('/preferences');
    await expect(page.getByLabel('Show amounts in')).toHaveValue('EUR');

    await page.getByLabel('Show amounts in').selectOption('');
    await page.getByLabel('Language', { exact: true }).selectOption('');

    await expect(page.getByText('Preferences saved.')).toBeVisible();
    await expect
      .poll(
        () =>
          calls.filter((c) => c.method === 'PATCH' && c.path.endsWith('/members/me')).at(-1)?.body,
      )
      .toEqual({ displayCurrency: null, locale: null });
  });

  test('changes the password, which signs this browser out too', async ({ page, ui }) => {
    const calls = await mockApi(page, { session: 'owner' });
    await page.goto('/preferences');

    await page.getByRole('button', { name: 'Change', exact: true }).click();
    await page.getByLabel('Current password').fill('a fixture password');
    await page.getByLabel('New password').fill('a longer fixture passphrase');
    await expect(page.getByText(/signs you out everywhere/i)).toBeVisible();
    await ui.shot('preferences-password');
    expect(await ui.a11y('preferences, password')).toBe(0);
    await page.getByRole('button', { name: 'Change password' }).click();

    await expect(page).toHaveURL(/\/login\?reason=password-changed$/);
    const sent = calls.filter((c) => c.method === 'POST' && c.path === '/api/auth/password');
    expect(sent).toHaveLength(1);
    expect(calls.some((c) => c.path === '/api/auth/logout')).toBe(false);
    ui.noErrors();
  });

  test('a user with no household sees the invitation prompt', async ({ page, ui }) => {
    await mockApi(page, { session: 'no-household' });
    await page.goto('/preferences');

    await expect(
      page.getByRole('heading', { name: 'You are not part of a household yet' }),
    ).toBeVisible();
    await ui.shot('preferences-no-membership');
  });

  test('a right-to-left locale mirrors the layout', async ({ page, ui }) => {
    await mockApi(page, { session: 'owner' });
    await page.goto('/preferences');
    await page.getByLabel('Language', { exact: true }).selectOption('ar-EG');

    // The profile read back after saving carries the locale, and the app applies it: the
    // document turns right-to-left, with no translation file needed for that.
    await expect(page.locator('html')).toHaveAttribute('dir', 'rtl');
    await expect(page.locator('html')).toHaveAttribute('lang', 'ar-EG');

    await ui.shot('preferences-rtl');
    await ui.noOverflow();
  });
});
