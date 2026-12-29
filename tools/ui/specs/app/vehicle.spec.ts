import { mockApi } from '../../helpers/mock-api.js';
import { expect, test } from '../../helpers/ui-test.js';
import { openOptionalFeatures } from '../../helpers/nav.js';

/**
 * A car's details and its estimated value (#151): `docs/features/assets.md`, *Vehicle value*.
 *
 * What these hold in place:
 *
 * - **About this car** on the car's Value history page: what it is, the end of its VIN (never the
 *   whole of it), what was paid, and the estimate in place of "Updated".
 * - **Edit details** opens the form in place; **Look up** is there only while the administrator
 *   has VIN lookup on, and says it sends only the VIN, and to whom.
 * - Saving with the estimate unticked sends `estimate: null`; a VIEWER has no Edit.
 * - **Admin → This instance** has a VIN lookup switch that says what is sent before it is on.
 *
 * Both viewports run; the dark theme is its own describe. Nothing here reaches NHTSA: the lookup
 * is answered by the mock (`fixtures/vehicle-value.ts`).
 */
test.describe('a car with its details filled in, as an owner', () => {
  test.beforeEach(async ({ page }) => {
    await mockApi(page, { session: 'owner', vehicle: 'filled' });
  });

  test('says what the car is, the end of its VIN, what was paid and the estimate', async ({
    page,
    ui,
  }) => {
    await page.goto('/assets/ast-0001/values');

    const card = page.getByTestId('vehicle-card');
    await expect(card.getByRole('heading', { name: 'About this car' })).toBeVisible();
    await expect(card).toContainText('2021 Subaru Outback Premium');
    await expect(card).toContainText('VIN ends in 123456');
    await expect(card).toContainText('Bought for $32,000.00');
    await expect(card.getByTestId('vehicle-estimate')).toHaveText(
      'Estimated: bought for $32,000.00 in March 2023, about 15% a year',
    );

    await ui.shot('vehicle-card');
    expect(await ui.a11y('vehicle card')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('the list says the value is an estimate, in words and with its chip', async ({
    page,
    ui,
  }) => {
    await page.goto('/assets');

    const source = page.getByTestId('asset-ast-0001').getByTestId('source');
    await expect(source).toContainText('Estimate · Aug 15');
    await expect(source.locator('app-chip')).toHaveText('Estimate');

    await ui.shot('vehicle-in-list');
    ui.noErrors();
  });

  test('edits the details in place, and turning the estimate off sends a null', async ({
    page,
    ui,
  }) => {
    await page.goto('/assets/ast-0001/values');
    await page.getByRole('button', { name: 'Edit details' }).click();

    await expect(page.getByRole('textbox', { name: 'VIN' })).toHaveValue('');
    await expect(page.getByText('The saved VIN ends in 123456')).toBeVisible();
    await expect(page.getByTestId('vin-lookup')).toHaveCount(0);
    await expect(page.getByTestId('estimate-settings')).toBeVisible();
    await ui.shot('vehicle-form');
    expect(await ui.a11y('vehicle form')).toBe(0);
    await ui.noOverflow();

    const saved = page.waitForRequest(
      (r) => r.method() === 'PUT' && r.url().endsWith('/api/assets/ast-0001/vehicle'),
    );
    await page.getByLabel('Estimate its value for me').uncheck();
    await page.getByRole('button', { name: 'Save details' }).click();
    const body = (await saved).postDataJSON() as Record<string, unknown>;

    expect(body['estimate']).toBeNull();
    expect(Object.hasOwn(body, 'vin')).toBe(false);
    await expect(page.getByText('Details saved.')).toBeVisible();
    await expect(page.getByTestId('vehicle-estimate')).toHaveText(
      'Not estimated. Its value is what you enter.',
    );
    ui.noErrors();
  });
});

test.describe('a car whose estimate was just turned on', () => {
  test('shows the typed value and says the day the estimate takes over', async ({ page, ui }) => {
    await mockApi(page, { session: 'owner', vehicle: 'waiting' });
    await page.goto('/assets/ast-0001/values');

    const card = page.getByTestId('vehicle-card');
    await expect(card.getByTestId('vehicle-estimate')).toHaveText(
      'Estimated: bought for $32,000.00 in March 2023, about 15% a year',
    );
    await expect(card.getByTestId('vehicle-shows-from')).toHaveText(
      /^Showing the value you entered until the estimate takes over on .*2026\.$/,
    );

    await ui.shot('vehicle-waiting');
    expect(await ui.a11y('vehicle card, waiting')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('says nothing of it once the estimate shows', async ({ page }) => {
    await mockApi(page, { session: 'owner', vehicle: 'filled' });
    await page.goto('/assets/ast-0001/values');

    await expect(page.getByTestId('vehicle-estimate')).toBeVisible();
    await expect(page.getByTestId('vehicle-shows-from')).toHaveCount(0);
  });
});

test.describe('the VIN lookup', () => {
  test.beforeEach(async ({ page }) => {
    await mockApi(page, {
      session: 'owner',
      adminSettings: { vinLookupEnabled: true },
    });
  });

  test('is offered, says only the VIN is sent, and fills what it knew', async ({ page, ui }) => {
    await page.goto('/assets/ast-0001/values');
    await page.getByRole('button', { name: 'Edit details' }).click();

    // Word for word, on both clients.
    await expect(page.getByTestId('vin-lookup-note')).toHaveText(
      "Sends only the VIN, to the US government's free decoder.",
    );
    await page.getByRole('textbox', { name: 'VIN' }).fill('4s4bsanc5m3000000');
    const asked = page.waitForRequest(
      (r) => r.method() === 'POST' && r.url().endsWith('/api/vin-lookup'),
    );
    await page.getByTestId('vin-lookup').click();
    expect((await asked).postDataJSON()).toEqual({ vin: '4s4bsanc5m3000000' });

    await expect(page.getByLabel('Make')).toHaveValue('SUBARU');
    await expect(page.getByLabel('Model year')).toHaveValue('2021');
    await expect(page.getByText('Filled in from the VIN. Check it, then save.')).toBeVisible();

    await ui.shot('vehicle-lookup');
    expect(await ui.a11y('vehicle lookup')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('the admin switch says what would be sent, and to whom', async ({ page, ui }) => {
    await page.goto('/admin');
    await openOptionalFeatures(page);

    await expect(page.getByRole('heading', { name: 'VIN lookup' })).toBeVisible();
    await expect(page.getByTestId('vin-lookup-sent')).toContainText(
      // The button is Fill in from the VIN since #180; the disclosure names it (98f35ed8).
      'Only when a member taps Fill in from the VIN, your server sends the VIN to vpic.nhtsa.dot.gov.',
    );
    await page.getByRole('heading', { name: 'VIN lookup' }).scrollIntoViewIfNeeded();
    await ui.shot('admin-vin-lookup');
    ui.noErrors();
  });
});

test.describe('a car, as a viewer', () => {
  test('shows the details and no way to change them', async ({ page, ui }) => {
    await mockApi(page, { session: 'viewer', vehicle: 'filled' });
    await page.goto('/assets/ast-0001/values');

    await expect(page.getByTestId('vehicle-card')).toContainText('2021 Subaru Outback Premium');
    await expect(page.getByRole('button', { name: 'Edit details' })).toHaveCount(0);
    ui.noErrors();
  });
});

test.describe('a car, in the dark theme', () => {
  test('the card and its form', async ({ page, ui }) => {
    await page.addInitScript(() => localStorage.setItem('budget-owl.theme', 'dark'));
    await mockApi(page, {
      session: 'owner',
      vehicle: 'filled',
      adminSettings: { vinLookupEnabled: true },
    });
    await page.goto('/assets/ast-0001/values');
    await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');

    await ui.shot('vehicle-card-dark');
    await page.getByRole('button', { name: 'Edit details' }).click();
    await ui.shot('vehicle-form-dark');
    expect(await ui.a11y('vehicle form, dark')).toBe(0);
    ui.noErrors();
  });
});
