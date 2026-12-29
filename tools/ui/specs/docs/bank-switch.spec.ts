import { expect, test } from '../../helpers/doc-capture.js';
import { mockApi } from '../../helpers/mock-api.js';
import { openOptionalFeatures } from '../../helpers/nav.js';

/**
 * Screens for the guide turn-on-bank-connections (#158, ADR-0077): the Bank connections switch in
 * Admin, off and then on. Everything renders from the demo fixtures
 * (ADR-0013); no key is in any of it, because no response carries one.
 */

test.beforeEach(async ({ page }) => {
  await page.setViewportSize({ width: 1280, height: 900 });
  await page.clock.setFixedTime(new Date('2026-12-20T12:00:00Z'));
});

test('@doc the bank connections switch', async ({ page, doc }) => {
  doc.guide('turn-on-bank-connections');
  await mockApi(page, { session: 'owner', adminSettings: { bankConnectionsEnabled: false } });

  await page.goto('/admin');
  await openOptionalFeatures(page);
  const section = page.locator('section[aria-labelledby="admin-bank-connections-heading"]');
  await expect(section).toBeVisible();
  await doc.capture(
    'off',
    'The Bank connections part of Admin, switched off, saying who links a bank and what the server then asks SimpleFIN.',
    { focus: section },
  );

  await section.getByRole('button', { name: 'Turn on bank connections' }).click();
  await expect(section).toContainText('Bank connections are on.');
  await doc.capture(
    'on',
    'Bank connections switched on, with the confirmation and a button to turn them off again.',
    { focus: section },
  );
});

test('@doc the bank connections switch without a key', async ({ page, doc }) => {
  doc.guide('turn-on-bank-connections');
  await mockApi(page, {
    session: 'owner',
    adminSettings: { bankConnectionsEnabled: false, bankConnectionsConfigured: false },
  });

  await page.goto('/admin');
  await openOptionalFeatures(page);
  const section = page.locator('section[aria-labelledby="admin-bank-connections-heading"]');
  await expect(section).toContainText('couldn’t make its key');
  await doc.capture(
    'no-key',
    'Bank connections in Admin with no button, saying the server couldn’t make its key and that its log says why.',
    { focus: section },
  );
});
