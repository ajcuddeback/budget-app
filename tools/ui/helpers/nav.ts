import { expect, type Page } from '@playwright/test';

/**
 * Makes every place reachable (#180's shell). From 64 rem the sidebar lists every place, so there
 * is nothing to open; below it the bottom bar's **More** opens the drawer with the rest. Does
 * nothing when the drawer is already open.
 *
 * Every NavigationEnd may shut the drawer, so a click that lands before the page's own first
 * navigation has finished can be undone a moment later. Wait for the page to settle, then check
 * the drawer stayed open, clicking again if a late navigation shut it.
 */
export async function openMore(page: Page): Promise<void> {
  await page.waitForLoadState('networkidle');
  const more = page
    .getByRole('navigation', { name: 'Places' })
    .getByRole('button', { name: 'More', exact: true });
  if (!(await more.isVisible())) {
    return;
  }
  const drawer = page
    .getByRole('dialog')
    .filter({ has: page.getByRole('navigation', { name: 'Main' }) });
  await expect(async () => {
    if (!(await drawer.isVisible())) {
      await more.click();
    }
    await expect(drawer).toBeVisible({ timeout: 1_000 });
  }).toPass({ timeout: 10_000 });
}
