import type { Locator, Page } from '@playwright/test';

/**
 * An account's one "More actions" menu on the accounts page (0.8.0): Import, Edit, Correct
 * balance, Archive and Delete sit behind it. Its button names the account, as the items do.
 */
export function accountMenu(page: Page, account: string): Locator {
  const name = account.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
  return page.locator('summary').filter({ hasText: new RegExp(`More actions\\s+${name}`) });
}

/** Opens [account]'s menu, so its items can be found by role and pressed. */
export async function openAccountMenu(page: Page, account: string): Promise<void> {
  await accountMenu(page, account).click();
}
