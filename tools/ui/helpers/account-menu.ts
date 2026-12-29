import type { Locator, Page } from '@playwright/test';

/**
 * An account's one "More actions" menu on the accounts page (0.8.0): Import, Edit, Correct
 * balance, Archive and Delete sit behind it. Its button names the account, as the items do.
 */
export function accountMenu(page: Page, account: string): Locator {
  const name = account.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
  return page.locator('summary').filter({ hasText: new RegExp(`More actions\\s+${name}`) });
}

/**
 * Opens the Accounts type tab (0.9.1) whose panel holds [account]'s row, when it is not the one
 * open. Each tab's panel is drawn and the others hidden, so the row is found in any of them.
 */
export async function showAccountTab(page: Page, account: string): Promise<void> {
  const name = account.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
  const panel = page
    .getByRole('tabpanel', { includeHidden: true })
    .filter({ has: page.locator('.row-title', { hasText: new RegExp(`^\\s*${name}`) }) })
    .first();
  if ((await panel.count()) === 0 || (await panel.isVisible())) {
    return;
  }
  const tab = await panel.getAttribute('aria-labelledby');
  if (tab) {
    await page.locator(`#${tab}`).click();
  }
}

/** Opens [account]'s menu, so its items can be found by role and pressed. */
export async function openAccountMenu(page: Page, account: string): Promise<void> {
  await showAccountTab(page, account);
  await accountMenu(page, account).click();
}
