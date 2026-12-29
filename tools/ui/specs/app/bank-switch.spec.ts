import { mockApi } from '../../helpers/mock-api.js';
import { mockBank } from '../../helpers/mock-bank.js';
import { expect, test } from '../../helpers/ui-test.js';
import { openOptionalFeatures } from '../../helpers/nav.js';

/**
 * Admin → Bank connections (#158, ADR-0077): the switch, where the key comes from, and what the
 * Banks page says while it is off. Both viewports, and the dark theme.
 */
test.describe('bank connections switch', () => {
  test('the administrator turns bank connections on', async ({ page, ui }) => {
    const calls = await mockApi(page, {
      session: 'owner',
      adminSettings: { bankConnectionsEnabled: false },
    });
    await page.goto('/admin');
    await openOptionalFeatures(page);

    const section = page.getByRole('region', { name: 'Bank connections' });
    await expect(section.getByText('Off. This server asks no bank for anything.')).toBeVisible();
    // Where the key comes from is System health's to say, not this switch's.
    await expect(section.getByText('key that locks')).toHaveCount(0);
    await section.scrollIntoViewIfNeeded();
    await ui.shot('admin-bank-connections-off');
    expect(await ui.a11y('admin, bank connections off')).toBe(0);

    await section.getByRole('button', { name: 'Turn on bank connections' }).click();

    await expect(section.getByText('Bank connections are on.')).toBeVisible();
    await expect(section.getByRole('button', { name: 'Turn off bank connections' })).toBeVisible();
    const patch = calls.find((c) => c.method === 'PATCH' && c.path === '/api/admin/settings');
    expect(patch?.body).toEqual({ bankConnectionsEnabled: true, version: 3 });
    await section.scrollIntoViewIfNeeded();
    await ui.shot('admin-bank-connections-on');
    await ui.noOverflow();
    ui.noErrors();
  });

  test('without a usable key there is no switch, only why', async ({ page, ui }) => {
    await mockApi(page, {
      session: 'owner',
      adminSettings: { bankConnectionsEnabled: false, bankConnectionsConfigured: false },
    });
    await page.goto('/admin');
    await openOptionalFeatures(page);

    const section = page.getByRole('region', { name: 'Bank connections' });
    await expect(section.getByText('this server couldn’t make its key')).toBeVisible();
    await expect(section.getByRole('button', { name: 'Turn on bank connections' })).toHaveCount(0);
    await section.scrollIntoViewIfNeeded();
    await ui.shot('admin-bank-connections-no-key');
    expect(await ui.a11y('admin, bank connections without a key')).toBe(0);
    ui.noErrors();
  });

  test('System health says where the key comes from, never the key', async ({ page, ui }) => {
    await mockApi(page, { session: 'owner' });
    await page.goto('/admin/health');
    const fact = page.getByTestId('health-connections-key');
    await expect(fact).toContainText('Connections key');
    await expect(fact).toContainText('Kept by this server');
    await fact.scrollIntoViewIfNeeded();
    await ui.shot('health-connections-key');
    ui.noErrors();
  });
});

test.describe('bank connections switch, in the dark theme', () => {
  test.beforeEach(async ({ page }) => {
    await page.addInitScript(() => localStorage.setItem('budget-owl.theme', 'dark'));
  });

  test('Admin and the Banks page while it is off', async ({ page, ui }) => {
    await page.clock.setFixedTime(new Date('2026-08-20T12:00:00Z'));
    await mockApi(page, { session: 'owner', adminSettings: { bankConnectionsEnabled: false } });
    await mockBank(page, { enabled: false });

    await page.goto('/admin');
    await openOptionalFeatures(page);
    await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');
    const section = page.getByRole('region', { name: 'Bank connections' });
    await expect(section.getByRole('button', { name: 'Turn on bank connections' })).toBeVisible();
    await section.scrollIntoViewIfNeeded();
    await ui.shot('admin-bank-connections-dark');
    expect(await ui.a11y('admin, bank connections, dark')).toBe(0);

    await page.goto('/bank-connections');
    await expect(
      page.getByText('Bank connections are off until you turn them on in Admin.'),
    ).toBeVisible();
    await ui.shot('bank-switched-off-dark');
    expect(await ui.a11y('banks off, dark')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });
});
