import { expect, test } from '../../helpers/doc-capture.js';
import { mockApi } from '../../helpers/mock-api.js';
import { openAccountMenu } from '../../helpers/account-menu.js';

/**
 * Screens for the correct-an-account-balance guide (#133). Renders against the demo fixtures
 * (ADR-0013); `balanceCorrection: 'demo'` makes the two routes stateful, so a saved correction
 * changes the balance and appears in the ledger. Runs on the frozen demo day, 20 August 2026.
 */

test.beforeEach(async ({ page }) => {
    await page.setViewportSize({ width: 1280, height: 720 });
    await page.clock.setFixedTime(new Date('2026-08-20T12:00:00Z'));
});

// The `doc` fixture installs its own mocks when a test starts, so ours go in after it.
const stage = (page: Parameters<typeof mockApi>[0]) =>
    mockApi(page, { session: 'owner', balanceCorrection: 'demo' });

test('@doc correct an account balance', async ({ page, doc }) => {
    doc.guide('correct-an-account-balance');
    await stage(page);
    await page.goto('/accounts');
    await openAccountMenu(page, 'Everyday Checking');
    const button = page.getByRole('button', { name: /^Correct balance Everyday Checking/ });
    await expect(button).toBeVisible();
    await doc.capture('button', "The Accounts screen with Everyday Checking's More actions menu open, showing Correct balance.", {
        highlight: button,
        step: 2,
    });

    await button.click();
    const dialog = page.getByRole('dialog');
    await expect(dialog).toContainText('Correct the balance of Everyday Checking');
    await doc.capture('sheet', 'The Correct the balance window before anything is typed.');

    await dialog.getByLabel('Balance at the bank').fill('2500');
    await dialog.getByLabel('On this date').fill('2026-08-10');
    await dialog.getByLabel('Note (optional)').fill('Matches the August statement');
    await expect(dialog).toContainText('Correction:');
    await expect(dialog).toContainText('Entries after');
    await doc.capture('figures', 'The window filled in, with the three figures: what Nightjar Budget has, the correction, and what today\'s balance will be.', {
        highlight: dialog.getByRole('button', { name: 'Correct balance', exact: true }),
        step: 7,
    });

    await dialog.getByRole('button', { name: 'Correct balance', exact: true }).click();
    await expect(page.getByText('Balance corrected.')).toBeVisible();
    await doc.capture('saved', 'The Accounts screen after the correction, with Everyday Checking now showing the corrected balance, and the subtotal changed to match.');

    await page.getByRole('link', { name: 'Transactions' }).first().click();
    const row = page.locator('.ledger').getByText('Balance correction');
    await expect(row).toBeVisible();
    await doc.capture('ledger', 'The Transactions list with a Balance correction row and its note.', { highlight: row });
});

test('@doc a balance that already matches', async ({ page, doc }) => {
    doc.guide('correct-an-account-balance');
    await stage(page);
    await page.goto('/accounts');
    await openAccountMenu(page, 'Everyday Checking');
    await page.getByRole('button', { name: /^Correct balance Everyday Checking/ }).click();
    const dialog = page.getByRole('dialog');
    await dialog.getByLabel('Balance at the bank').fill('2480.15');
    await expect(dialog).toContainText('Already matches. Nothing to correct.');
    await doc.capture('matches', 'The window saying Already matches. Nothing to correct., with Correct balance greyed out.');
});

test('@doc a credit card is asked what is owed', async ({ page, doc }) => {
    doc.guide('correct-an-account-balance');
    await stage(page);
    await page.goto('/accounts');
    await openAccountMenu(page, 'Travel Card');
    await page.getByRole('button', { name: /^Correct balance Travel Card/ }).click();
    const dialog = page.getByRole('dialog');
    await dialog.getByLabel('Owed at the bank').fill('350.00');
    await expect(dialog).toContainText('more owed');
    await doc.capture('card', 'The window for the Travel Card: Owed at the bank holding 350.00 with I owe this chosen, and the figures read as owed.', {
        highlight: dialog.locator('app-balance-field .field'),
    });
});

test('@doc an overdrawn account', async ({ page, doc }) => {
    doc.guide('correct-an-account-balance');
    await stage(page);
    await page.goto('/accounts');
    await openAccountMenu(page, 'Everyday Checking');
    await page.getByRole('button', { name: /^Correct balance Everyday Checking/ }).click();
    const dialog = page.getByRole('dialog');
    await dialog.getByRole('radio', { name: 'Below zero (overdrawn)' }).check();
    await dialog.getByLabel('Balance at the bank').fill('45.10');
    await expect(dialog).toContainText('Correction:');
    await doc.capture('overdrawn', 'The window for Everyday Checking with 45.10 typed and Below zero (overdrawn) chosen beside it.', {
        highlight: dialog.locator('app-balance-field .field'),
    });
});
