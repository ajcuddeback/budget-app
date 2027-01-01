import { expect, test } from '../../helpers/doc-capture.js';
import { mockApi } from '../../helpers/mock-api.js';

/**
 * Screens for the guide save-up-for-a-bill (#212). `saveUp: true` is a server that offers it, with
 * Car insurance ($480.00 a year, due April 30) saving into Emergency Fund: $120.00 saved, August's
 * $40.00 still to set aside (`DEMO_SAVE_UP`).
 */

test.beforeEach(async ({ page }) => {
  // The fixtures live in August 2026: the real clock would show another month.
  await page.clock.setFixedTime(new Date('2026-08-20T12:00:00Z'));
  await page.setViewportSize({ width: 1280, height: 900 });
});

test('@doc switch on Save up for it', async ({ page, doc }) => {
  doc.guide('save-up-for-a-bill');
  await mockApi(page, { session: 'owner', saveUp: true });
  await page.goto('/bills');
  await page.getByRole('button', { name: 'Add a bill' }).first().click();
  const dialog = page.getByRole('dialog');
  await dialog.getByLabel('Name').fill('Car insurance');
  await dialog.getByLabel('Amount', { exact: true }).fill('480');
  await dialog.getByLabel('How often').selectOption('YEARLY');
  const toggle = dialog.getByRole('switch', { name: 'Save up for it' });
  await toggle.check();
  await dialog.getByLabel('Into').selectOption({ label: 'Emergency Fund' });
  await toggle.scrollIntoViewIfNeeded();
  await doc.capture(
    'bill-form',
    'The Add a bill window for Car insurance, 480, every year, with Save up for it switched on, Into set to Emergency Fund and an Already saved box.',
    { focus: dialog, highlight: toggle, step: 1 },
  );
});

test('@doc set this month’s share aside', async ({ page, doc }) => {
  doc.guide('save-up-for-a-bill');
  await mockApi(page, { session: 'owner', saveUp: true });
  await page.goto('/bills');
  const saving = page.getByRole('region', { name: 'Saving up' });
  const insurance = saving.getByRole('listitem').filter({ hasText: 'Car insurance' });
  await expect(insurance.getByText('Saving $40.00/mo · $120.00 of $480.00')).toBeVisible();
  await insurance.scrollIntoViewIfNeeded();
  const button = insurance.getByRole('button', { name: /Set aside/ });
  await doc.capture(
    'saving-up-card',
    'The Saving up card: Car insurance, Saving $40.00/mo · $120.00 of $480.00, due Apr 30, 2027, with a Set aside button.',
    { highlight: button, step: 1 },
  );
  await button.click();
  const dialog = page.getByRole('dialog');
  await expect(dialog.getByLabel('Amount')).toHaveValue('40');
  await doc.capture(
    'set-aside',
    'The Set aside for Car insurance window: Amount 40, From Everyday Checking, today’s date, and Already moved it? Link it.',
    { focus: dialog },
  );
});
