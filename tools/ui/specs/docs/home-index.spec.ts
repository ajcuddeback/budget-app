import { expect, test } from '../../helpers/doc-capture.js';
import { mockApi } from '../../helpers/mock-api.js';
import { openOptionalFeatures } from '../../helpers/nav.js';

/**
 * Screens for the guides turn-on-the-house-price-index and follow-house-prices-for-your-home
 * (#150, #63). The Maple Street house and the index are shape fixtures
 * (`fixtures/home-index.ts`): $372,000.00 paid on 1 June 2025, in Ohio.
 */

test.beforeEach(async ({ page }) => {
  await page.setViewportSize({ width: 1280, height: 900 });
  await page.clock.setFixedTime(new Date('2026-12-20T12:00:00Z'));
});

test('@doc the house price index switch', async ({ page, doc }) => {
  doc.guide('turn-on-the-house-price-index');
  await mockApi(page, { session: 'owner' });

  await page.goto('/admin');
  await openOptionalFeatures(page);
  const section = page.locator('section[aria-labelledby="admin-house-price-index-heading"]');
  await expect(section).toBeVisible();
  await doc.capture(
    'off',
    'The House price index part of Admin, switched off, saying what the server would download, from where, and that nothing is sent.',
    { focus: section },
  );

  await section.getByRole('button', { name: 'Turn on the house price index' }).click();
  await expect(section).toContainText('The house price index is on.');
  await doc.capture(
    'on',
    'The House price index switched on, with the confirmation, "Not downloaded yet." and a button to turn it off again.',
    { focus: section },
  );
});

test('@doc a home following house prices', async ({ page, doc }) => {
  doc.guide('follow-house-prices-for-your-home');
  await mockApi(page, { session: 'owner', withHome: true, homeIndex: 'on' });

  await page.goto('/assets');
  const prompt = page.getByRole('button', {
    name: /^Follow house prices\s+Maple Street house/,
  });
  await expect(prompt).toBeVisible();
  await doc.capture(
    'before',
    'The Maple Street house’s card on Things you own at $372,000.00, Your value · Jun 1, 2025, with Follow house prices among its actions.',
    { focus: page.getByTestId('asset-ast-0005'), highlight: prompt, step: 1 },
  );

  await prompt.click();
  const dialog = page.getByRole('dialog', { name: 'Edit asset' });
  await expect(dialog.getByLabel('Follow house prices in your area')).toBeChecked();
  await expect(dialog.getByTestId('index-sends')).toHaveText(
    'Downloads a public price index. Sends nothing about your home.',
  );
  await dialog.getByLabel('Place').selectOption({ label: 'Ohio' });
  await doc.capture(
    'form',
    'Edit asset with Follow house prices in your area ticked, the note that it downloads a public price index and sends nothing about your home, Area set to State and Place set to Ohio.',
    { focus: dialog },
  );

  await dialog.getByRole('button', { name: 'Save' }).click();
  await expect(dialog).toBeHidden();
  const estimate = page.getByTestId('asset-ast-0005').getByTestId('source');
  await expect(estimate).toContainText('Estimate · ');
  await doc.capture(
    'following',
    'The Maple Street house’s card now at $388,686.18, with the Estimate chip and Estimate · and the day of the figure.',
    { highlight: estimate },
  );
});
