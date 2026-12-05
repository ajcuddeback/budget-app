import { mockApi, openAllMetals } from '../../helpers/mock-api.js';
import { expect, test } from '../../helpers/ui-test.js';

/**
 * What the household's metals were worth over time, and a holding's Bought and Sold entries:
 * `docs/features/assets.md`, *Value history* (#80).
 *
 * What these hold in place, so a later redesign cannot quietly drop it:
 *
 * - **One line per metal held**, a range switch, and per metal and in total what it is worth now
 *   and how far it moved over the range.
 * - **The resolution is said**, subtly, and **a note appears when live prices are off**.
 * - **An entry the server refuses is refused out loud, naming the date.**
 * - **A VIEWER reads the chart and the entries and has no control that writes.**
 * - **A server a release behind (404) draws no chart**, and nothing else on the page breaks.
 *
 * Both viewports run (the config's `desktop` and `mobile` projects). The gold sovereigns
 * (`ast-0002`, 79.88 g) are bought 82.88 g and sold 3 g; the silver bars (`ast-0003`) are one buy.
 * See `fixtures/metal-history.ts`.
 */
test.describe('metals over time, as an owner', () => {
    test.beforeEach(async ({ page }) => {
        await mockApi(page, { session: 'owner' });
        await openAllMetals(page);
    });

    test('draws a line per metal, with what each is worth now and how far it moved', async ({
        page,
        ui,
    }) => {
        await page.goto('/assets');

        await expect(page.getByRole('heading', { name: 'Metals over time' })).toBeVisible();
        await expect(page.getByRole('button', { name: '1 month' })).toHaveAttribute('aria-pressed', 'true');
        await expect(page.getByRole('img', { name: 'Gold value over time' })).toBeVisible();
        await expect(page.getByRole('img', { name: 'Silver value over time' })).toBeVisible();
        await expect(page.getByRole('region', { name: 'Gold', exact: true })).toBeVisible();
        await expect(page.locator('app-line-chart polyline')).toHaveCount(2);
        await expect(page.getByTestId('metal-history-meta')).toHaveText(/Every price update · Values in USD/);
        const table = page.getByRole('table', { name: 'Metals over time' });
        await expect(table.getByRole('row', { name: /^Gold \$5,511\.58 [+-]\$/ })).toBeVisible();
        await expect(table.getByRole('row', { name: /^Silver \$571\.83 [+-]\$/ })).toBeVisible();
        await expect(table.getByRole('row', { name: /^Total \$6,083\.41 [+-]\$/ })).toBeVisible();
        await expect(page.getByText(/Live prices are off/)).toHaveCount(0);

        await ui.shot('metal-history-1m');
        expect(await ui.a11y('assets, metals over time')).toBe(0);
        await ui.noOverflow();
        ui.noErrors();
    });

    test('switches range and says each one’s resolution', async ({ page, ui }) => {
        await page.goto('/assets');
        await expect(page.getByTestId('metal-history-meta')).toBeVisible();

        const meta = page.getByTestId('metal-history-meta');
        for (const [name, said] of [
            ['1 week', 'Every price update'],
            ['3 months', 'One point a day'],
            ['1 year', 'One point a day'],
            ['All', 'One point a week'],
        ] as const) {
            await page.getByRole('button', { name, exact: true }).click();
            await expect(page.getByRole('button', { name, exact: true })).toHaveAttribute('aria-pressed', 'true');
            await expect(meta).toContainText(said);
            await expect(page.locator('app-line-chart polyline')).toHaveCount(2);
            await ui.shot(`metal-history-${name.replace(' ', '-').toLowerCase()}`);
        }
        expect(await ui.a11y('assets, metals over time, all')).toBe(0);
        await ui.noOverflow();
        ui.noErrors();
    });

    test('says a metal held with no stored price has none, and still draws the others', async ({
        page,
        ui,
    }) => {
        await mockApi(page, { session: 'owner', metalHistory: 'unpriced' });
        await openAllMetals(page);
        await page.goto('/assets');

        const table = page.getByRole('table', { name: 'Metals over time' });
        await expect(table.getByRole('row', { name: /^Platinum No price yet/ })).toBeVisible();
        await expect(page.locator('app-line-chart polyline')).toHaveCount(2);
        await ui.shot('metal-history-unpriced');
        expect(await ui.a11y('assets, a metal with no price')).toBe(0);
        ui.noErrors();
    });

    test('says so when there is no history yet', async ({ page, ui }) => {
        await mockApi(page, { session: 'owner', metalHistory: 'empty' });
        await openAllMetals(page);
        await page.goto('/assets');

        await expect(page.getByText('No price history yet. It builds as prices come in.')).toBeVisible();
        await expect(page.locator('app-line-chart')).toHaveCount(0);
        await ui.shot('metal-history-empty');
        expect(await ui.a11y('assets, no metal history')).toBe(0);
        ui.noErrors();
    });

    test('adds one line when live prices are off', async ({ page, ui }) => {
        await mockApi(page, { session: 'owner', metalHistory: 'live-off' });
        await openAllMetals(page);
        await page.goto('/assets');

        await expect(page.getByText('Live prices are off, so this uses the daily prices stored.')).toBeVisible();
        await expect(page.getByTestId('metal-history-meta')).toContainText('One point a day');
        await ui.shot('metal-history-live-off');
        expect(await ui.a11y('assets, live prices off')).toBe(0);
        await ui.noOverflow();
        ui.noErrors();
    });

    test('a failed read says so and can be tried again; the holdings stay', async ({ page, ui }) => {
        await mockApi(page, { session: 'owner', metalHistory: 'error' });
        await openAllMetals(page);
        await page.goto('/assets');

        await expect(page.getByRole('heading', { name: 'Metals over time' })).toBeVisible();
        await expect(page.getByRole('alert')).toBeVisible();
        await expect(page.getByRole('button', { name: 'Try again' })).toBeVisible();
        await expect(page.getByText('Gold sovereigns', { exact: true }).first()).toBeVisible();
        await ui.shot('metal-history-error');
        expect(await ui.a11y('assets, metal history failed')).toBe(0);
        // No ui.noErrors(): the browser itself logs the 500 this test provokes on purpose.
    });

    test('a server a release behind hides the chart without an error', async ({ page, ui }) => {
        await mockApi(page, { session: 'owner', metalHistory: 'unsupported' });
        await openAllMetals(page);
        await page.goto('/assets');

        await expect(page.getByText('Gold sovereigns', { exact: true }).first()).toBeVisible();
        await expect(page.getByRole('heading', { name: 'Metals over time' })).toHaveCount(0);
        await expect(page.getByRole('alert')).toHaveCount(0);
        await ui.shot('metal-history-unsupported');
        // No ui.noErrors(): the browser itself logs the 404 this test provokes on purpose.
    });
});

test.describe('bought and sold entries, as an owner', () => {
    test.beforeEach(async ({ page }) => {
        await mockApi(page, { session: 'owner' });
        await openAllMetals(page);
    });

    test('lists the entries and the holding they add up to', async ({ page, ui }) => {
        await page.goto('/assets');
        await page.getByRole('link', { name: /Bought and sold\s+Gold sovereigns/ }).click();

        await expect(page.getByRole('heading', { level: 1, name: 'Bought and sold' })).toBeVisible();
        await expect(page.getByTestId('holding-now')).toHaveText('79.88 g');
        await expect(page.getByText(/^\s*Sold 3 g\s*$/)).toBeVisible();
        await expect(page.getByText(/^\s*Bought 82.88 g\s*$/)).toBeVisible();
        await ui.shot('metal-entries');
        expect(await ui.a11y('metal entries')).toBe(0);
        await ui.noOverflow();
        ui.noErrors();
    });

    test('adds an entry and says what the holding is now', async ({ page, ui }) => {
        await page.goto('/assets/ast-0002/entries');
        await expect(page.getByTestId('holding-now')).toHaveText('79.88 g');

        await page.getByLabel('Weight (grams)').fill('5');
        await page.getByRole('button', { name: 'Add entry' }).click();

        await expect(page.getByText('Added. You now hold 84.88 g.')).toBeVisible();
        await expect(page.getByTestId('holding-now')).toHaveText('84.88 g');
        await expect(page.getByText(/^\s*Bought 5 g\s*$/)).toBeVisible();
        await ui.shot('metal-entries-added');
        expect(await ui.a11y('metal entries, added')).toBe(0);
        await ui.noOverflow();
        ui.noErrors();
    });

    test('refuses a sale that would leave less than nothing, naming the date', async ({ page, ui }) => {
        await page.goto('/assets/ast-0002/entries');

        await page.getByLabel('Sold').check();
        await page.getByLabel('Weight (grams)').fill('500');
        await page.getByRole('button', { name: 'Add entry' }).click();

        const alert = page.getByRole('alert');
        await expect(alert).toContainText(/less than zero on .*\d{4}/);
        await expect(page.getByTestId('holding-now')).toHaveText('79.88 g');
        await expect(page.getByText(/^\s*Sold 500 g\s*$/)).toHaveCount(0);
        await ui.shot('metal-entries-refused');
        expect(await ui.a11y('metal entries, refused')).toBe(0);
        await ui.noOverflow();
        // No ui.noErrors(): the browser itself logs the 400 this test provokes on purpose.
    });

    test('does not send a weight of zero', async ({ page }) => {
        await page.goto('/assets/ast-0002/entries');

        await page.getByLabel('Weight (grams)').fill('0');
        await page.getByRole('button', { name: 'Add entry' }).click();

        await expect(page.getByText('This value was not accepted. Check it and try again.')).toBeVisible();
        await expect(page.getByTestId('holding-now')).toHaveText('79.88 g');
    });

    test('deletes an entry after asking, and says what the holding is now', async ({ page, ui }) => {
        await page.goto('/assets/ast-0002/entries');

        await page.getByRole('button', { name: /^Delete\s+Sold 3 g/ }).click();
        const dialog = page.getByRole('dialog', { name: 'Delete this entry?' });
        await expect(dialog).toBeVisible();
        await ui.shot('metal-entries-delete');
        await dialog.getByRole('button', { name: 'Delete' }).click();

        await expect(page.getByText('Deleted. You now hold 82.88 g.')).toBeVisible();
        await expect(page.getByTestId('holding-now')).toHaveText('82.88 g');
        await expect(page.getByText(/^\s*Sold 3 g\s*$/)).toHaveCount(0);
        await ui.shot('metal-entries-deleted');
        expect(await ui.a11y('metal entries, deleted')).toBe(0);
        ui.noErrors();
    });

    test('refuses deleting the purchase a later sale relies on', async ({ page, ui }) => {
        await page.goto('/assets/ast-0002/entries');

        await page.getByRole('button', { name: /^Delete\s+Bought 82.88 g/ }).click();
        await page.getByRole('dialog').getByRole('button', { name: 'Delete' }).click();

        await expect(page.getByRole('alert')).toContainText(/less than zero on/);
        await expect(page.getByTestId('holding-now')).toHaveText('79.88 g');
        await ui.shot('metal-entries-delete-refused');
        // No ui.noErrors(): the browser itself logs the 400 this test provokes on purpose.
    });
});

test.describe('metals over time and entries, as a viewer', () => {
    test.beforeEach(async ({ page }) => {
        await mockApi(page, { session: 'viewer' });
        await openAllMetals(page);
    });

    test('reads the chart and the entries and has no control that writes', async ({ page, ui }) => {
        await page.goto('/assets');
        await expect(page.getByRole('heading', { name: 'Metals over time' })).toBeVisible();
        await page.getByRole('button', { name: '3 months', exact: true }).click();
        await expect(page.getByTestId('metal-history-meta')).toContainText('One point a day');

        await page.getByRole('link', { name: /Bought and sold\s+Gold sovereigns/ }).click();
        await expect(page.getByTestId('holding-now')).toHaveText('79.88 g');
        await expect(page.getByText(/^\s*Sold 3 g\s*$/)).toBeVisible();
        await expect(page.getByRole('main').getByRole('button')).toHaveCount(0);
        await expect(page.getByRole('button', { name: /Add entry|Delete/ })).toHaveCount(0);
        await expect(page.locator('form')).toHaveCount(0);
        await ui.shot('metal-entries-viewer');
        expect(await ui.a11y('metal entries, viewer')).toBe(0);
        ui.noErrors();
    });
});

test.describe('metals over time and entries, in the dark theme', () => {
    test.beforeEach(async ({ page }) => {
        await mockApi(page, { session: 'owner' });
        await openAllMetals(page);
        await page.addInitScript(() => localStorage.setItem('budget-owl.theme', 'dark'));
    });

    test('the chart, its table and the entries stay legible', async ({ page, ui }) => {
        await page.goto('/assets');
        await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');
        await expect(page.locator('app-line-chart polyline')).toHaveCount(2);
        await page.getByRole('button', { name: '1 year', exact: true }).click();
        await expect(page.getByTestId('metal-history-meta')).toContainText('One point a day');
        await ui.shot('metal-history-dark');
        expect(await ui.a11y('assets, metals over time, dark')).toBe(0);
        await ui.noOverflow();

        await page.goto('/assets/ast-0002/entries');
        await expect(page.getByTestId('holding-now')).toHaveText('79.88 g');
        await ui.shot('metal-entries-dark');
        expect(await ui.a11y('metal entries, dark')).toBe(0);
        await ui.noOverflow();
        ui.noErrors();
    });

    test('a refused entry stays legible', async ({ page, ui }) => {
        await page.goto('/assets/ast-0002/entries');
        await page.getByLabel('Sold').check();
        await page.getByLabel('Weight (grams)').fill('500');
        await page.getByRole('button', { name: 'Add entry' }).click();
        await expect(page.getByRole('alert')).toContainText(/less than zero on/);
        await ui.shot('metal-entries-refused-dark');
        expect(await ui.a11y('metal entries, refused, dark')).toBe(0);
    });
});
