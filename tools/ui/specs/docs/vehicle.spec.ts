import { expect, test } from '../../helpers/doc-capture.js';
import { mockApi } from '../../helpers/mock-api.js';
import { openOptionalFeatures } from '../../helpers/nav.js';

/**
 * Screens for the guide estimate-your-cars-value (#151). The car is the demo household's Subaru;
 * its details, the estimate and the lookup's answer are the hand-written shape in
 * `fixtures/vehicle-value.ts`. Nothing here reaches NHTSA.
 */

test.beforeEach(async ({ page }) => {
  await page.setViewportSize({ width: 1280, height: 900 });
  await page.clock.setFixedTime(new Date('2026-08-20T12:00:00Z'));
});

test('@doc filling in a car and estimating its value', async ({ page, doc }) => {
  doc.guide('estimate-your-cars-value');
  await mockApi(page, { session: 'owner', adminSettings: { vinLookupEnabled: true } });

  await page.goto('/assets?tab=vehicles');
  const prompt = page.getByRole('link', { name: /Estimate its value from what you paid/ });
  await expect(prompt).toBeVisible();
  await doc.capture(
    'prompt',
    'The Subaru Outback on the Vehicles tab, with the line Estimate its value from what you paid under it.',
    { focus: prompt.locator('xpath=ancestor::section[1]'), highlight: prompt, step: 1 },
  );

  await prompt.click();
  const card = page.getByTestId('vehicle-card');
  await expect(card.getByLabel('Estimate its value for me')).toBeChecked();
  await card.getByRole('textbox', { name: 'VIN' }).fill('4S4BTANC5M3000000');
  await card.getByTestId('vin-lookup').click();
  await expect(card.getByLabel('Make')).toHaveValue('SUBARU');
  await doc.capture(
    'lookup',
    'The details form after Look up: the VIN typed in, the note that only the VIN is sent to vpic.nhtsa.dot.gov, and the year, make and model filled in.',
    { focus: card },
  );

  await card.getByLabel('Price paid (USD)').fill('32000');
  await card.getByLabel('Date bought').fill('2023-03-15');
  await card.getByLabel('Bought new or used?').selectOption('used');
  const settings = card.getByTestId('estimate-settings');
  await expect(settings).toBeVisible();
  await settings.scrollIntoViewIfNeeded();
  await doc.capture(
    'estimate',
    'Estimate its value for me ticked: a note that it is worked out on your server, Yearly drop 15, and Start from What I paid.',
    { focus: card },
  );

  await card.getByRole('button', { name: 'Save details' }).click();
  await expect(card.getByTestId('vehicle-estimate')).toContainText('Estimated: bought for');
  await card.scrollIntoViewIfNeeded();
  await doc.capture(
    'saved',
    'About this car after saving: 2021 SUBARU Outback, bought for $32,000.00, and Estimated: bought for $32,000.00 in March 2023, about 15% a year.',
    { focus: card },
  );
});

test('@doc the estimate on the Assets page', async ({ page, doc }) => {
  doc.guide('estimate-your-cars-value');
  await mockApi(page, { session: 'owner', vehicle: 'filled' });

  await page.goto('/assets?tab=vehicles');
  const line = page.getByText('Estimated: bought for $32,000.00 in March 2023, about 15% a year');
  await expect(line).toBeVisible();
  await doc.capture(
    'list',
    'Subaru Outback on the Vehicles tab with its estimated value and the line Estimated: bought for $32,000.00 in March 2023, about 15% a year.',
    // The row alone: the chart above is the value-history shape, not this estimate.
    { focus: line.locator('xpath=ancestor::section[1]'), highlight: line },
  );
});

test('@doc the VIN lookup switch', async ({ page, doc }) => {
  doc.guide('estimate-your-cars-value');
  await mockApi(page, { session: 'owner' });

  await page.goto('/admin');
  await openOptionalFeatures(page);
  const section = page.locator('section[aria-labelledby="admin-vin-lookup-heading"]');
  await section.scrollIntoViewIfNeeded();
  await doc.capture(
    'admin',
    'The VIN lookup part of Admin, switched off: it sends the VIN to vpic.nhtsa.dot.gov only when a member taps Look up, and nothing else.',
    { focus: section, highlight: section.getByRole('button', { name: 'Turn on VIN lookup' }) },
  );
});
