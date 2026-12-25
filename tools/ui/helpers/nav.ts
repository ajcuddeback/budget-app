import { expect, type Page } from '@playwright/test';

/**
 * Opens the main navigation's More menu (#91), where every page but the four the phone has as
 * tabs lives. Does nothing when it is already open.
 *
 * Every NavigationEnd shuts the menu (app.ts), so a click that lands before the page's own first
 * navigation has finished is undone a moment later. Wait for the page to settle, then check the
 * menu stayed open, clicking again if a late navigation shut it.
 */
export async function openMore(page: Page): Promise<void> {
  const more = page.getByRole('navigation', { name: 'Main' }).locator('details');
  await page.waitForLoadState('networkidle');
  await expect(async () => {
    if (!(await more.evaluate((details: HTMLDetailsElement) => details.open))) {
      await more.locator('summary').click();
    }
    expect(await more.evaluate((details: HTMLDetailsElement) => details.open)).toBe(true);
  }).toPass({ timeout: 10_000 });
}
