import { mockApi, openAllMetals } from '../../helpers/mock-api.js';
import { expect, test } from '../../helpers/ui-test.js';

/**
 * The Assets tabs (#101) and a non-metal asset's value history (#102):
 * `docs/features/assets.md`, *As built (web, #101)* and *As built (web, #102)*.
 *
 * What these hold in place, so a later redesign cannot quietly drop it:
 *
 * - **One tab per kind held**, in the order Metals, Property, Vehicles, Other; the open tab is in
 *   the URL; the tabs work from the keyboard.
 * - **Each tab shows the kind's total, then its chart, then its assets.** Property, Vehicles and
 *   Other draw *Value over time* as a **step line**.
 * - **The Value history page** lists a car, a home or a guitar's dated values newest first, adds
 *   one, deletes one, and never lets the last one go. A VIEWER reads and has no control.
 * - **A server a release behind (404) draws no chart** and shows no error.
 *
 * Both viewports run (the config's `desktop` and `mobile` projects); the dark theme is its own
 * describe. The harness adds a home (`withHome`) to the demo's car (`ast-0001`), guitar
 * (`ast-0004`) and two metals; each non-metal asset has four dated values (`fixtures/asset-values.ts`).
 */
test.describe('assets tabs, as an owner', () => {
    test.beforeEach(async ({ page }) => {
        await mockApi(page, { session: 'owner', withHome: true });
        await openAllMetals(page);
    });

    test('has a tab for every kind held, and opens on Metals', async ({ page, ui }) => {
        await page.goto('/assets');

        await expect(page.getByRole('tablist', { name: 'Kinds of asset' })).toBeVisible();
        await expect(page.getByRole('tab')).toHaveText(['Metals', 'Property', 'Vehicles', 'Other']);
        await expect(page.getByRole('tab', { name: 'Metals' })).toHaveAttribute('aria-selected', 'true');
        await expect(page.getByTestId('tab-total')).toContainText('$6,083.41');
        await expect(page.getByRole('heading', { name: 'Metals over time' })).toBeVisible();
        await expect(page.getByText('Gold sovereigns', { exact: true }).first()).toBeVisible();
        await expect(page.getByText('Maple Street house')).toHaveCount(0);
        await expect(page.getByRole('button', { name: 'Add an asset' })).toBeVisible();

        await ui.shot('assets-tabs-metals');
        expect(await ui.a11y('assets, metals tab')).toBe(0);
        await ui.noOverflow();
        ui.noErrors();
    });

    test('the Property tab: total, Value over time as steps, then the home', async ({ page, ui }) => {
        await page.goto('/assets');
        await page.getByRole('tab', { name: 'Property' }).click();

        await expect(page).toHaveURL(/[?&]tab=property/);
        await expect(page.getByRole('tab', { name: 'Property' })).toHaveAttribute('aria-selected', 'true');
        await expect(page.getByTestId('tab-total')).toContainText('$412,000.00');
        await expect(page.getByRole('heading', { name: 'Value over time' })).toBeVisible();
        await expect(page.getByText('Maple Street house', { exact: true }).first()).toBeVisible();
        await expect(page.getByText('Gold sovereigns')).toHaveCount(0);
        await expect(page.getByRole('button', { name: 'Add an asset' })).toBeVisible();

        await page.getByRole('button', { name: '1 year', exact: true }).click();
        await expect(page.getByRole('button', { name: '1 year', exact: true })).toHaveAttribute(
            'aria-pressed',
            'true',
        );
        await expect(page.getByRole('img', { name: 'Maple Street house value over time' })).toBeVisible();
        // Four dated values, three of them inside the year, drawn as steps: more points than values.
        const points = await page.locator('app-line-chart polyline').getAttribute('points');
        expect(points!.trim().split(/\s+/).length).toBeGreaterThanOrEqual(6);

        await ui.shot('assets-tabs-property');
        expect(await ui.a11y('assets, property tab')).toBe(0);
        await ui.noOverflow();
        ui.noErrors();
    });

    test('the Vehicles and Other tabs each have their own chart and list', async ({ page, ui }) => {
        await page.goto('/assets?tab=vehicles');
        await expect(page.getByRole('tab', { name: 'Vehicles' })).toHaveAttribute('aria-selected', 'true');
        await expect(page.getByTestId('tab-total')).toContainText('$16,500.00');
        await page.getByRole('button', { name: '1 year', exact: true }).click();
        await expect(page.getByRole('img', { name: 'Subaru Outback value over time' })).toBeVisible();
        await expect(page.getByText(/Equity \$5,850\.00/)).toBeVisible();
        await ui.shot('assets-tabs-vehicles');
        expect(await ui.a11y('assets, vehicles tab')).toBe(0);

        await page.getByRole('tab', { name: 'Other' }).click();
        await expect(page.getByTestId('tab-total')).toContainText('$4,200.00');
        await page.getByRole('button', { name: '1 year', exact: true }).click();
        await expect(page.getByRole('img', { name: '1968 Gibson guitar value over time' })).toBeVisible();
        await ui.shot('assets-tabs-other');
        expect(await ui.a11y('assets, other tab')).toBe(0);
        await ui.noOverflow();
        ui.noErrors();
    });

    test('a link opens its tab, and an unknown tab opens the first', async ({ page }) => {
        await page.goto('/assets?tab=other');
        await expect(page.getByRole('tab', { name: 'Other' })).toHaveAttribute('aria-selected', 'true');
        await page.goto('/assets?tab=nonsense');
        await expect(page.getByRole('tab', { name: 'Metals' })).toHaveAttribute('aria-selected', 'true');
    });

    test('the tabs work from the keyboard, and the open one is in the URL', async ({ page, ui }) => {
        await page.goto('/assets');
        const metals = page.getByRole('tab', { name: 'Metals' });
        await metals.focus();

        await page.keyboard.press('ArrowRight');
        await expect(page.getByRole('tab', { name: 'Property' })).toBeFocused();
        await expect(page).toHaveURL(/[?&]tab=property/);
        await page.keyboard.press('End');
        await expect(page.getByRole('tab', { name: 'Other' })).toBeFocused();
        await expect(page.getByRole('tab', { name: 'Other' })).toHaveAttribute('aria-selected', 'true');
        await page.keyboard.press('ArrowRight');
        await expect(metals).toBeFocused();
        await page.keyboard.press('ArrowLeft');
        await expect(page.getByRole('tab', { name: 'Other' })).toBeFocused();
        await page.keyboard.press('Home');
        await expect(metals).toHaveAttribute('aria-selected', 'true');

        await ui.shot('assets-tabs-keyboard-focus');
        ui.noErrors();
    });

    test('Net worth still links to Assets, and back keeps the page', async ({ page }) => {
        await page.goto('/net-worth');
        await page.getByRole('link', { name: 'Assets' }).first().click();
        await expect(page.getByRole('heading', { level: 1, name: 'Assets' })).toBeVisible();
        await expect(page.getByRole('tablist')).toBeVisible();
    });
});

test.describe('value history, as an owner', () => {
    test.beforeEach(async ({ page }) => {
        await mockApi(page, { session: 'owner', withHome: true });
    });

    test('each non-metal asset links to its value history', async ({ page }) => {
        await page.goto('/assets?tab=other');
        await page.getByRole('link', { name: /Value history\s+1968 Gibson guitar/ }).click();
        await expect(page.getByRole('heading', { level: 1, name: 'Value history' })).toBeVisible();
        await expect(page).toHaveURL(/\/assets\/ast-0004\/values/);
    });

    test('shows the value now, a step chart and the values newest first', async ({ page, ui }) => {
        await page.goto('/assets/ast-0004/values');

        await expect(page.getByTestId('value-now')).toHaveText('$4,200.00');
        await page.getByRole('button', { name: '1 year', exact: true }).click();
        await expect(page.getByRole('img', { name: '1968 Gibson guitar value over time' })).toBeVisible();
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
        await expect(page.getByText("That asset isn't here, or it has no value history.")).toBeVisible();
        await ui.shot('value-history-not-found');
        // No ui.noErrors(): the browser itself logs the 404 this test provokes on purpose.
    });
});

test.describe('assets tabs and value history, as a viewer', () => {
    test.beforeEach(async ({ page }) => {
        await mockApi(page, { session: 'viewer', withHome: true });
    });

    test('reads every tab and the value history and has no control that writes', async ({ page, ui }) => {
        await page.goto('/assets?tab=property');
        await expect(page.getByTestId('tab-total')).toContainText('$412,000.00');
        await expect(page.getByRole('button', { name: /Add an asset|Edit|Delete/ })).toHaveCount(0);

        await page.getByRole('link', { name: /Value history\s+Maple Street house/ }).click();
        await expect(page.getByTestId('value-now')).toHaveText('$412,000.00');
        await expect(page.locator('ul.rows .row')).toHaveCount(4);
        await expect(page.locator('form')).toHaveCount(0);
        await expect(page.getByRole('button', { name: /Add value|Delete/ })).toHaveCount(0);
        await ui.shot('value-history-viewer');
        expect(await ui.a11y('value history, viewer')).toBe(0);
        ui.noErrors();
    });
});

test.describe('assets tabs and value history, on a server a release behind', () => {
    test('draw no chart and show no error', async ({ page, ui }) => {
        await mockApi(page, { session: 'owner', withHome: true, assetValues: 'unsupported' });
        await page.goto('/assets?tab=property');

        await expect(page.getByText('Maple Street house', { exact: true }).first()).toBeVisible();
        await expect(page.getByRole('heading', { name: 'Value over time' })).toHaveCount(0);
        await expect(page.getByRole('alert')).toHaveCount(0);
        await ui.shot('assets-tabs-unsupported');
        // No ui.noErrors(): the browser itself logs the 404 this test provokes on purpose.
    });
});

test.describe('assets tabs and value history, in the dark theme', () => {
    test.beforeEach(async ({ page }) => {
        await mockApi(page, { session: 'owner', withHome: true });
        await openAllMetals(page);
        await page.addInitScript(() => localStorage.setItem('budget-owl.theme', 'dark'));
    });

    test('the tabs, the charts and the value history stay legible', async ({ page, ui }) => {
        await page.goto('/assets');
        await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');
        await expect(page.getByRole('heading', { name: 'Metals over time' })).toBeVisible();
        await ui.shot('assets-tabs-metals-dark');
        expect(await ui.a11y('assets tabs, metals, dark')).toBe(0);
        await ui.noOverflow();

        await page.getByRole('tab', { name: 'Property' }).click();
        await page.getByRole('button', { name: '1 year', exact: true }).click();
        await expect(page.getByRole('img', { name: 'Maple Street house value over time' })).toBeVisible();
        await ui.shot('assets-tabs-property-dark');
        expect(await ui.a11y('assets tabs, property, dark')).toBe(0);
        await ui.noOverflow();

        await page.goto('/assets/ast-0005/values');
        await page.getByRole('button', { name: '1 year', exact: true }).click();
        await expect(page.getByRole('img', { name: 'Maple Street house value over time' })).toBeVisible();
        await ui.shot('value-history-dark');
        expect(await ui.a11y('value history, dark')).toBe(0);
        await ui.noOverflow();
        ui.noErrors();
    });
});
