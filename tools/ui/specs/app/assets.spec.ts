import { mockApi } from '../../helpers/mock-api.js';
import { expect, test } from '../../helpers/ui-test.js';

/**
 * Assets, net worth, the debt page's equity line and the live-prices switch:
 * `docs/features/assets.md`, UI section.
 *
 * Every figure comes from `tools/ui/fixtures/asset-api.generated.ts`, which `DemoFixtureIT`
 * generates from the real backend. What is pinned here is what would otherwise render as a lie:
 * a value without its source, a live price without its age, an equity without its loan, a
 * `VIEWER` with a control.
 */
test.describe('assets, as an owner', () => {
    test.beforeEach(async ({ page }) => {
        await mockApi(page, { session: 'owner' });
    });

    test('lists each asset by kind with its value, where it came from, and the equity', async ({
        page,
        ui,
    }) => {
        await page.goto('/assets');

        await expect(page.getByRole('heading', { level: 1, name: 'Assets' })).toBeVisible();
        await expect(page.getByRole('heading', { name: 'Vehicles' })).toBeVisible();
        await expect(page.getByRole('heading', { name: 'Precious metals' })).toBeVisible();
        await expect(page.getByText(/Equity \$5,850\.00 · owes \$10,650\.00 on Car loan/)).toBeVisible();
        await expect(page.getByText(/Spot \$2,341\.10\/oz/)).toBeVisible();
        await expect(page.getByText('79.88 g, purity 0.9167')).toBeVisible();
        await expect(page.getByText('Updated August 2026')).toBeVisible();
        await expect(page.getByRole('link', { name: 'Assets' }).first()).toBeVisible();

        await ui.shot('assets-list');
        expect(await ui.a11y('assets, the list')).toBe(0);
        await ui.noOverflow();
        ui.noErrors();
    });

    test('adds a metal holding with the live price offered', async ({ page, ui }) => {
        await page.goto('/assets');
        await page.getByRole('button', { name: 'Add an asset' }).first().click();
        const dialog = page.getByRole('dialog', { name: 'Add an asset' });
        await expect(dialog).toBeVisible();

        await dialog.getByLabel('What it is').selectOption('PRECIOUS_METAL');
        await dialog.getByLabel('Name').fill('Krugerrands');
        await dialog.getByLabel('Metal').selectOption('GOLD');
        await dialog.getByLabel('Weight').fill('2');
        await dialog.getByLabel('Purity').fill('0.9167');
        await dialog.getByLabel('The live spot price').check();
        await expect(dialog.getByLabel('Value', { exact: true })).toHaveCount(0);

        await ui.shot('assets-add-metal');
        expect(await ui.a11y('assets, adding a metal holding')).toBe(0);
        await ui.noOverflow();
        ui.noErrors();
    });

    test('shows net worth, its parts, what is left out, and the assets trend', async ({
        page,
        ui,
    }) => {
        await page.goto('/net-worth');

        await expect(page.getByRole('heading', { level: 1, name: 'Net worth' })).toBeVisible();
        await expect(page.getByText('$8,585.12')).toBeVisible();
        await expect(page.getByRole('heading', { name: 'Not in this total' })).toBeVisible();
        await expect(page.getByText('Berlin Savings')).toBeVisible();
        await expect(page.getByRole('heading', { name: 'What your assets were worth' })).toBeVisible();
        await expect(page.locator('table.trend-table tbody tr')).toHaveCount(3);

        await ui.shot('net-worth');
        expect(await ui.a11y('net worth')).toBe(0);
        await ui.noOverflow();
        ui.noErrors();
    });

    test('the car loan’s page states the equity in the car', async ({ page, ui }) => {
        await page.goto('/debt-plan/deb-0002');

        await expect(
            page.getByText(/Subaru Outback equity \$5,850\.00 · value \$16,500\.00, owed \$10,650\.00/),
        ).toBeVisible();

        await ui.shot('debt-detail-equity');
        expect(await ui.a11y('debt detail with equity')).toBe(0);
        ui.noErrors();
    });

    test('Home adds a net worth card', async ({ page, ui }) => {
        await page.goto('/home');

        await expect(page.getByRole('heading', { name: 'Net worth' })).toBeVisible();
        await ui.shot('home-net-worth');
        ui.noErrors();
    });

    test('the administrator sees what live prices would send, and where', async ({ page, ui }) => {
        await page.goto('/admin');

        await expect(page.getByRole('heading', { name: 'Live metal prices' })).toBeVisible();
        await expect(page.getByText(/your server asks api\.gold-api\.com for the spot price/)).toBeVisible();
        await page.getByRole('button', { name: 'Turn on live metal prices' }).click();
        await expect(page.getByText(/Live metal prices are on\./)).toBeVisible();

        await ui.shot('admin-metal-prices');
        expect(await ui.a11y('admin, live metal prices')).toBe(0);
        await ui.noOverflow();
        ui.noErrors();
    });
});

test.describe('assets, as a viewer', () => {
    test.beforeEach(async ({ page }) => {
        await mockApi(page, { session: 'viewer' });
    });

    test('every figure and no control', async ({ page, ui }) => {
        await page.goto('/assets');

        await expect(page.getByText(/Equity \$5,850\.00/)).toBeVisible();
        await expect(page.getByRole('button', { name: /Add an asset|Edit|Delete/ })).toHaveCount(0);
        await ui.shot('assets-viewer');
        ui.noErrors();
    });
});

test.describe('assets, in the dark theme', () => {
    test.beforeEach(async ({ page }) => {
        await mockApi(page, { session: 'owner' });
        await page.addInitScript(() => localStorage.setItem('budget-owl.theme', 'dark'));
    });

    test('the list, net worth and its chart stay legible', async ({ page, ui }) => {
        await page.goto('/assets');
        await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');
        await expect(page.getByText(/Equity \$5,850\.00/)).toBeVisible();
        await ui.shot('assets-list-dark');
        expect(await ui.a11y('assets in dark')).toBe(0);
        await ui.noOverflow();

        await page.goto('/net-worth');
        await expect(page.getByText('$8,585.12')).toBeVisible();
        await ui.shot('net-worth-dark');
        expect(await ui.a11y('net worth in dark')).toBe(0);
        await ui.noOverflow();
        ui.noErrors();
    });
});
