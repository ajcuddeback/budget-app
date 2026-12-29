import type { Page } from '@playwright/test';
import { mockApi } from '../../helpers/mock-api.js';
import { expect, test } from '../../helpers/ui-test.js';
import { openAccountMenu } from '../../helpers/account-menu.js';

/**
 * Correct balance: `docs/features/accounts.md`, "Correct balance" (#133), the web half.
 *
 * What these hold in place:
 *
 * - **The action sits beside Edit** for an owner or member, with the account's name for a screen
 *   reader, and a viewer is offered nothing.
 * - **Every figure on the sheet is the server's.** The sheet shows what Nightjar Budget had, the
 *   correction, and, when later entries exist, what today's balance will be.
 * - **Saving changes the balance and leaves a labelled row** in the ledger: "Balance correction"
 *   where a payee would be, no "Needs a category", and nothing to do but edit its note or delete it.
 * - **A server a release behind** answers 404 and the sheet says so in words.
 *
 * Runs on the frozen demo day, 20 August 2026.
 */

const FROZEN = new Date('2026-08-20T12:00:00Z');

async function open(page: Page): Promise<void> {
  await page.clock.setFixedTime(FROZEN);
  await page.goto('/accounts');
}

const dialog = (page: Page) => page.getByRole('dialog');

async function fillSheet(page: Page): Promise<void> {
  await openAccountMenu(page, 'Everyday Checking');
  await page.getByRole('button', { name: /^Correct balance Everyday Checking/ }).click();
  await expect(dialog(page)).toContainText('Correct the balance of Everyday Checking');
  await dialog(page).getByLabel('Balance at the bank').fill('2500');
  await dialog(page).getByLabel('On this date').fill('2026-08-10');
  await dialog(page).getByLabel('Note (optional)').fill('Matches the August statement');
  await expect(dialog(page)).toContainText('Nightjar Budget has');
}

async function flow(page: Page, ui: Parameters<Parameters<typeof test>[2]>[0]['ui'], tag: string) {
  await open(page);
  await fillSheet(page);
  await expect(dialog(page)).toContainText('Correction:');
  await expect(dialog(page)).toContainText('Entries after');
  await ui.shot(`correct-balance-sheet-${tag}`);
  expect(await ui.a11y(`the correct balance sheet, ${tag}`)).toBe(0);
  await ui.noOverflow();

  await dialog(page).getByRole('button', { name: 'Correct balance', exact: true }).click();
  await expect(page.getByText('Balance corrected.')).toBeVisible();
  await expect(dialog(page)).toHaveCount(0);
  await ui.shot(`correct-balance-saved-${tag}`);
  expect(await ui.a11y(`accounts after a correction, ${tag}`)).toBe(0);

  await page.getByRole('link', { name: 'Transactions' }).first().click();
  const rows = page.locator('.ledger');
  await expect(rows.getByText('Balance correction')).toBeVisible();
  await expect(rows.getByText('Matches the August statement')).toBeVisible();
  await ui.shot(`correct-balance-ledger-${tag}`);
  expect(await ui.a11y(`the ledger with a correction, ${tag}`)).toBe(0);
  await ui.noOverflow();
  ui.noErrors();
}

test.describe('Correct balance, as an owner', () => {
  test.beforeEach(async ({ page }) => {
    await mockApi(page, { session: 'owner', balanceCorrection: 'demo' });
  });

  test('previews, saves, and leaves a labelled ledger row', async ({ page, ui }) => {
    await flow(page, ui, 'light');
  });

  test('a balance that already matches cannot be saved', async ({ page }) => {
    await open(page);
    await openAccountMenu(page, 'Everyday Checking');
    await page.getByRole('button', { name: /^Correct balance Everyday Checking/ }).click();
    await dialog(page).getByLabel('Balance at the bank').fill('2480.15');
    await expect(dialog(page)).toContainText('Already matches. Nothing to correct.');
    await expect(
      dialog(page).getByRole('button', { name: 'Correct balance', exact: true }),
    ).toBeDisabled();
  });
});

test.describe('Correct balance, in the dark theme', () => {
  test('reads correctly in the dark', async ({ page, ui }) => {
    await page.addInitScript(() => localStorage.setItem('budget-owl.theme', 'dark'));
    await mockApi(page, { session: 'owner', balanceCorrection: 'demo' });
    await flow(page, ui, 'dark');
    await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');
  });
});

/**
 * A sign without a minus key (#147): a card is asked what is owed, as the bank shows it, and any
 * other account has Money in it / Below zero (overdrawn) beside the figure. Both themes, both viewports.
 */
async function signs(page: Page, ui: Parameters<Parameters<typeof test>[2]>[0]['ui'], tag: string) {
  await open(page);
  await openAccountMenu(page, 'Travel Card');
  await page.getByRole('button', { name: /^Correct balance Travel Card/ }).click();
  await expect(dialog(page)).toContainText('Correct the balance of Travel Card');
  const owed = dialog(page).getByRole('radiogroup', { name: 'Who owes whom' });
  await expect(owed.getByRole('radio', { name: 'I owe this', exact: true })).toBeChecked();
  const preview = page.waitForRequest(
    (request) =>
      request.url().endsWith('/balance-corrections/preview') &&
      request.postDataJSON()?.statedBalance === '-350.00',
  );
  await dialog(page).getByLabel('Owed at the bank').fill('350.00');
  await preview;
  await expect(dialog(page)).toContainText('owed');
  await expect(dialog(page)).toContainText('more owed');
  await ui.shot(`correct-balance-card-${tag}`);
  expect(await ui.a11y(`correct balance on a card, ${tag}`)).toBe(0);
  await ui.noOverflow();
  await dialog(page).getByRole('button', { name: 'Cancel' }).click();

  await openAccountMenu(page, 'Everyday Checking');
  await page.getByRole('button', { name: /^Correct balance Everyday Checking/ }).click();
  const side = dialog(page).getByRole('radiogroup', { name: 'Money in it or below zero' });
  await expect(side.getByRole('radio', { name: 'Money in it' })).toBeChecked();
  await side.getByRole('radio', { name: 'Below zero (overdrawn)' }).check();
  const overdrawn = page.waitForRequest(
    (request) =>
      request.url().endsWith('/balance-corrections/preview') &&
      request.postDataJSON()?.statedBalance === '-45.10',
  );
  await dialog(page).getByLabel('Balance at the bank').fill('45.10');
  await overdrawn;
  await expect(dialog(page)).toContainText('Correction:');
  await ui.shot(`correct-balance-overdrawn-${tag}`);
  expect(await ui.a11y(`correct balance overdrawn, ${tag}`)).toBe(0);
  await ui.noOverflow();
  ui.noErrors();
}

test.describe('Correct balance, without a minus key (#147)', () => {
  test('a card asks what is owed; an account can be overdrawn', async ({ page, ui }) => {
    await mockApi(page, { session: 'owner', balanceCorrection: 'demo' });
    await signs(page, ui, 'light');
  });

  test('reads correctly in the dark', async ({ page, ui }) => {
    await page.addInitScript(() => localStorage.setItem('budget-owl.theme', 'dark'));
    await mockApi(page, { session: 'owner', balanceCorrection: 'demo' });
    await signs(page, ui, 'dark');
  });
});

test.describe('Correct balance, as a viewer and on an older server', () => {
  test('offers a viewer nothing', async ({ page }) => {
    await mockApi(page, { session: 'viewer', balanceCorrection: 'demo' });
    await open(page);
    await expect(page.getByRole('heading', { name: 'Accounts', level: 1 })).toBeVisible();
    await expect(page.getByRole('button', { name: /Correct balance/ })).toHaveCount(0);
    await expect(page.locator('summary').filter({ hasText: 'More actions' })).toHaveCount(0);
  });

  test('says so in words when the server has no such route', async ({ page, ui }) => {
    await mockApi(page, { session: 'owner', balanceCorrection: 'unsupported' });
    await open(page);
    await openAccountMenu(page, 'Everyday Checking');
    await page.getByRole('button', { name: /^Correct balance Everyday Checking/ }).click();
    await dialog(page).getByLabel('Balance at the bank').fill('2500');
    await expect(dialog(page).getByRole('alert')).toBeVisible();
    await ui.shot('correct-balance-older-server');
  });
});
