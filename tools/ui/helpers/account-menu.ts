import { expect, type Locator, type Page } from '@playwright/test';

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
  // The list must be drawn first, or a row not found yet would read as "no tabs to switch".
  await page.getByRole('heading', { name: 'Accounts', level: 1 }).waitFor();
  await page.locator('.row-title:visible, section.empty:visible').first().waitFor();
  // The same name can sit in more than one panel (a card's account and its usage line), and the
  // hidden panels are still in the page. So ask whether any of its rows is shown, never just the
  // first one, which may be in a panel that is never opened.
  const shown = page.locator('.row-title:visible').filter({ hasText: account });
  if ((await page.locator('.row-title').filter({ hasText: account }).count()) === 0) return;
  if ((await shown.count()) > 0) return;
  const tabs = page.getByRole('tab');
  for (let i = 0; i < (await tabs.count()); i++) {
    const tab = tabs.nth(i);
    await tab.click();
    await expect(tab).toHaveAttribute('aria-selected', 'true');
    if ((await shown.count()) > 0) return;
  }
  throw new Error(`No Accounts tab shows a row named ${account}`);
}

/** Opens [account]'s menu, so its items can be found by role and pressed. */
export async function openAccountMenu(page: Page, account: string): Promise<void> {
  await showAccountTab(page, account);
  await accountMenu(page, account).click();
}
