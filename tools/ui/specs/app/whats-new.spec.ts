import { mockApi } from '../../helpers/mock-api.js';
import { expect, test } from '../../helpers/ui-test.js';

test.describe("what's new", () => {
    test.beforeEach(async ({ page }) => {
        await mockApi(page, { session: 'viewer' });
    });

    test('lists each version with its date and bullets', async ({ page, ui }) => {
        await page.goto('/whats-new');

        await expect(page.getByRole('heading', { name: "What's new", level: 1 })).toBeVisible();
        await expect(page.getByRole('heading', { level: 2 })).toHaveCount(2);
        await expect(page.getByText('Debts grouped by type')).toBeVisible();
        await ui.shot('whats-new');
        expect(await ui.a11y("what's new")).toBe(0);
        await ui.noOverflow();
        ui.noErrors();
    });

    test('is legible in dark', async ({ page, ui }) => {
        await page.goto('/whats-new');
        await page.getByRole('button', { name: /dark theme/i }).click();

        await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');
        await ui.shot('whats-new-dark');
        expect(await ui.a11y("what's new, dark")).toBe(0);
        await ui.noOverflow();
    });

    test('Home offers the newest version once, until it is dismissed', async ({ page, ui }) => {
        await page.goto('/home');

        const notice = page.getByRole('status').filter({ hasText: 'Updated to 0.5.1' });
        await expect(notice).toBeVisible();
        await ui.shot('whats-new-home-notice');
        expect(await ui.a11y('home notice')).toBe(0);

        await notice.getByRole('button', { name: 'Dismiss' }).click();
        await expect(notice).toHaveCount(0);
        await page.reload();
        await expect(page.getByRole('heading', { level: 1 })).toBeVisible();
        await expect(page.getByText('Updated to 0.5.1')).toHaveCount(0);
    });

    test('Home notice in dark', async ({ page, ui }) => {
        await page.goto('/home');
        await page.getByRole('button', { name: /dark theme/i }).click();

        await expect(page.getByText('Updated to 0.5.1')).toBeVisible();
        await ui.shot('whats-new-home-notice-dark');
        expect(await ui.a11y('home notice, dark')).toBe(0);
    });
});
