import type { Page } from '@playwright/test';

/**
 * Opens the main navigation's More menu (#91), where every page but the four the phone has as
 * tabs lives. Does nothing when it is already open.
 */
export async function openMore(page: Page): Promise<void> {
  const more = page.getByRole('navigation', { name: 'Main' }).locator('details');
  if (!(await more.evaluate((details: HTMLDetailsElement) => details.open))) {
    await more.locator('summary').click();
  }
}
