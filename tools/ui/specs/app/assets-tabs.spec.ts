import { mockApi } from '../../helpers/mock-api.js';
import { expect, test } from '../../helpers/ui-test.js';

/**
 * Things you own in groups (#180, which replaced the kind tabs of #101) and a non-metal asset's
 * value history (#102): `docs/features/assets.md`, UI section.
 *
 * What these hold in place, so a later redesign cannot quietly drop it:
 *
 * - **A group for each kind held**, in the order Homes, Vehicles, Precious metals,
 *   Investments, Everything else; a card for each thing, its name the way to its own page.
 * - **The Value history page** lists a car, a home or a guitar's dated values newest first, adds
 *   one, deletes one, and never lets the last one go. A VIEWER reads and has no control.
 * - **A server a release behind (404)** draws no chart and shows no error.
 *
 * Both viewports run (the config's `desktop` and `mobile` projects); the dark theme is its own
 * describe. The harness adds a home (`withHome`) to the demo's car (`ast-0001`), guitar
 * (`ast-0004`) and two metals; each non-metal asset has four dated values (`fixtures/asset-values.ts`).
 */
test.describe('things you own, with a home, as an owner', () => {
  test.beforeEach(async ({ page }) => {
    await mockApi(page, { session: 'owner', withHome: true });
  });

  test('groups every kind held, in order, with the home and the car together', async ({
    page,
    ui,
  }) => {
    await page.goto('/assets');

    await expect(page.getByRole('tablist')).toHaveCount(0);
    await expect(page.locator('.group-name')).toHaveText([
      'Homes',
      'Vehicles',
      'Precious metals',
      'Everything else',
    ]);
    const homes = page.locator('section.group').first();
    // Each card is titled by its name; the actions repeat it for a screen reader.
    await expect(
      homes.getByRole('heading', { level: 3, name: 'Maple Street house', exact: true }),
    ).toBeVisible();
    await expect(
      page
        .getByTestId('group-vehicles')
        .getByRole('heading', { level: 3, name: 'Subaru Outback', exact: true }),
    ).toBeVisible();
    await expect(page.getByRole('heading', { name: 'Metals over time' })).toBeVisible();
    await expect(page.getByRole('button', { name: 'Add something' })).toBeVisible();

    await ui.shot('assets-groups');
    expect(await ui.a11y('things you own, groups')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('an old tab link opens the whole list', async ({ page }) => {
    await page.goto('/assets?tab=other');
    await expect(page.locator('.group-name')).toHaveCount(4);
  });

  test('Net worth’s Things you own opens this page', async ({ page }) => {
    await page.goto('/net-worth');
    await page.getByTestId('part-assets').click();
    await expect(page.getByRole('heading', { level: 1, name: 'Things you own' })).toBeVisible();
  });
});

test.describe('value history, as an owner', () => {
  test.beforeEach(async ({ page }) => {
    await mockApi(page, { session: 'owner', withHome: true });
  });

  test('each non-metal asset’s name opens its value history', async ({ page }) => {
    await page.goto('/assets');
    await page.getByRole('link', { name: '1968 Gibson guitar', exact: true }).click();
    await expect(page.getByRole('heading', { level: 1, name: 'Value history' })).toBeVisible();
    await expect(page).toHaveURL(/\/assets\/ast-0004\/values/);
  });

  test('shows the value now, a step chart and the values newest first', async ({ page, ui }) => {
    await page.goto('/assets/ast-0004/values');

    await expect(page.getByTestId('value-now')).toHaveText('$4,200.00');
    await page.getByRole('button', { name: '1 year', exact: true }).click();
    await expect(
      page.getByRole('img', { name: '1968 Gibson guitar value over time' }),
    ).toBeVisible();
    const rows = page.locator('ul.rows .row');
    await expect(rows).toHaveCount(4);
    await expect(rows.first()).toContainText('$4,200.00');
    await expect(rows.first()).toContainText('Entered by you');
    await expect(rows.last()).toContainText('$3,600.00');

    await ui.shot('value-history');
    expect(await ui.a11y('value history')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('adds a past value, and the list and the chart move', async ({ page, ui }) => {
    await page.goto('/assets/ast-0004/values');
    await expect(page.locator('ul.rows .row')).toHaveCount(4);

    await page.locator('#value-date').fill('2025-11-01');
    await page.locator('#value-amount').fill('3300');
    await page.getByRole('button', { name: 'Add value' }).click();

    await expect(page.getByText('Value added.')).toBeVisible();
    await expect(page.locator('ul.rows .row')).toHaveCount(5);
    await expect(page.locator('ul.rows .row').last()).toContainText('$3,300.00');
    // The newest value is still the value now.
    await expect(page.getByTestId('value-now')).toHaveText('$4,200.00');
    await ui.shot('value-history-added');
    expect(await ui.a11y('value history, added')).toBe(0);
    ui.noErrors();
  });

  test('does not take a date after today', async ({ page, ui }) => {
    await page.goto('/assets/ast-0004/values');

    await page.locator('#value-date').fill('2999-01-01');
    await page.locator('#value-amount').fill('3300');
    await page.getByRole('button', { name: 'Add value' }).click();

    await expect(page.getByText('Choose today or an earlier date.')).toBeVisible();
    await expect(page.locator('ul.rows .row')).toHaveCount(4);
    await ui.shot('value-history-future-date');
    expect(await ui.a11y('value history, future date')).toBe(0);
  });

  test('deletes a value after asking, then keeps the last one', async ({ page, ui }) => {
    await page.goto('/assets/ast-0004/values');

    await page.getByRole('button', { name: /^Delete\s+\$3,600\.00/ }).click();
    const dialog = page.getByRole('dialog', { name: 'Delete this value?' });
    await expect(dialog).toBeVisible();
    await ui.shot('value-history-delete');
    await dialog.getByRole('button', { name: 'Delete' }).click();
    await expect(page.getByText('Value deleted.')).toBeVisible();
    await expect(page.locator('ul.rows .row')).toHaveCount(3);

    for (const value of ['$3,900.00', '$4,000.00']) {
      await page.getByRole('button', { name: new RegExp(`^Delete\\s+\\${value}`) }).click();
      await page.getByRole('dialog').getByRole('button', { name: 'Delete' }).click();
      await expect(page.getByRole('dialog')).toHaveCount(0);
    }

    await expect(page.locator('ul.rows .row')).toHaveCount(1);
    await expect(page.getByRole('button', { name: /^Delete\s+\$4,200\.00/ })).toBeDisabled();
    await expect(page.getByText('An asset keeps at least one value.')).toBeVisible();
    await expect(page.getByTestId('value-now')).toHaveText('$4,200.00');
    await ui.shot('value-history-last-kept');
    expect(await ui.a11y('value history, last value kept')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('says a metal holding has no value history', async ({ page, ui }) => {
    await page.goto('/assets/ast-0002/values');
    await expect(
      page.getByText("That asset isn't here, or it has no value history."),
    ).toBeVisible();
    await ui.shot('value-history-not-found');
    // No ui.noErrors(): the browser itself logs the 404 this test provokes on purpose.
  });
});

test.describe('things you own and value history, as a viewer', () => {
  test.beforeEach(async ({ page }) => {
    await mockApi(page, { session: 'viewer', withHome: true });
  });

  test('reads every card and the value history and has no control that writes', async ({
    page,
    ui,
  }) => {
    await page.goto('/assets');
    await expect(page.getByText('Maple Street house', { exact: true })).toBeVisible();
    await expect(
      page.getByRole('button', { name: /Add something|Update the value|I sold it|Delete/ }),
    ).toHaveCount(0);

    await page.getByRole('link', { name: 'Maple Street house', exact: true }).click();
    await expect(page.getByTestId('value-now')).toHaveText('$412,000.00');
    await expect(page.locator('ul.rows .row')).toHaveCount(4);
    await expect(page.locator('form')).toHaveCount(0);
    await expect(page.getByRole('button', { name: /Add value|Delete/ })).toHaveCount(0);
    await ui.shot('value-history-viewer');
    expect(await ui.a11y('value history, viewer')).toBe(0);
    ui.noErrors();
  });
});

test.describe('things you own, on a server with no value history', () => {
  test('lists every card and shows no error', async ({ page, ui }) => {
    await mockApi(page, { session: 'owner', withHome: true, assetValues: 'unsupported' });
    await page.goto('/assets');

    await expect(page.getByText('Maple Street house', { exact: true }).first()).toBeVisible();
    await expect(page.getByRole('alert')).toHaveCount(0);
    await ui.shot('assets-values-unsupported');
    // No ui.noErrors(): the browser itself logs the 404 this test provokes on purpose.
  });
});

test.describe('things you own and value history, in the dark theme', () => {
  test.beforeEach(async ({ page }) => {
    await mockApi(page, { session: 'owner', withHome: true });
    await page.addInitScript(() => localStorage.setItem('budget-owl.theme', 'dark'));
  });

  test('the cards, the metals chart and the value history stay legible', async ({ page, ui }) => {
    await page.goto('/assets');
    await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');
    await expect(page.getByRole('heading', { name: 'Metals over time' })).toBeVisible();
    await ui.shot('assets-groups-dark');
    expect(await ui.a11y('things you own, dark')).toBe(0);
    await ui.noOverflow();

    await page.goto('/assets/ast-0005/values');
    await page.getByRole('button', { name: '1 year', exact: true }).click();
    await expect(
      page.getByRole('img', { name: 'Maple Street house value over time' }),
    ).toBeVisible();
    await ui.shot('value-history-dark');
    expect(await ui.a11y('value history, dark')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });
});
