import type { Page } from '@playwright/test';
import { mockApi, type MockSession } from '../../helpers/mock-api.js';
import { mockBank, type BankOptions } from '../../helpers/mock-bank.js';
import { expect, test } from '../../helpers/ui-test.js';

/**
 * Bank connections on the web: `docs/features/bank-connections.md`.
 *
 * Runs on the frozen demo day, 20 August 2026, at both viewports.
 */

async function start(page: Page, bank: BankOptions, session: MockSession = 'owner') {
  await page.clock.setFixedTime(new Date('2026-08-20T12:00:00Z'));
  await mockApi(page, { session, balanceCorrection: 'demo' });
  return mockBank(page, bank);
}

type Ui = Parameters<Parameters<typeof test>[2]>[0]['ui'];

async function check(ui: Ui, label: string) {
  await ui.shot(label);
  expect(await ui.a11y(label)).toBe(0);
  await ui.noOverflow();
  ui.noErrors();
}

async function connectLinkSync(page: Page, ui: Ui, tag: string) {
  const calls = await start(page, { connection: 'none', acknowledged: false });
  await page.goto('/bank-connections');
  await expect(page.getByRole('heading', { name: 'Before you connect' })).toBeVisible();
  await check(ui, `bank-notice-${tag}`);
  await page.getByLabel('I understand').check();
  await page.getByRole('button', { name: 'Continue' }).click();

  const field = page.getByLabel('SimpleFIN setup token');
  await expect(field).toHaveAttribute('type', 'password');
  await field.fill('aW52ZW50ZWQ=');
  await check(ui, `bank-connect-${tag}`);
  await page.getByRole('button', { name: 'Connect', exact: true }).click();

  await expect(page.getByRole('heading', { name: 'Link accounts' })).toBeVisible();
  const cards = page.locator('app-bank-link-card');
  await expect(cards).toHaveCount(3);
  await cards.nth(0).getByLabel('Link to an existing account').check();
  await cards.nth(1).getByLabel('Create a new account').check();
  await cards.nth(1).getByLabel('Type').selectOption('SAVINGS');
  await expect(page.getByText('Vaults not listed?')).toBeVisible();
  await check(ui, `bank-link-accounts-${tag}`);
  await page.getByRole('button', { name: 'Save links' }).click();

  await expect(page.getByText('Saved.')).toBeVisible();
  await page.getByRole('button', { name: 'Sync now' }).click();
  await expect(page.getByText('Synced.')).toBeVisible();
  await check(ui, `bank-connections-synced-${tag}`);

  const saved = calls.find((one) => one.path.endsWith('/links'))?.body as {
    links: Array<Record<string, unknown>>;
  };
  expect(saved.links).toEqual([
    {
      accountKey: 'a'.repeat(64),
      action: 'LINK',
      accountId: 'acc-0001',
      syncFrom: '2026-08-21',
    },
    {
      accountKey: 'b'.repeat(64),
      action: 'CREATE',
      name: 'Holiday Savings',
      type: 'SAVINGS',
      openingBalance: '800.00',
    },
  ]);
}

async function answer(page: Page, ui: Ui, tag: string) {
  await start(page, { questions: true });
  await page.goto('/bank-connections');
  await page.getByRole('link', { name: '2 bank transactions need an answer' }).first().click();
  await expect(page.getByRole('heading', { name: 'Same one?', level: 1 })).toBeVisible();
  await expect(page.getByRole('button', { name: 'Same one' })).toHaveCount(1);
  await expect(page.getByText('Skip keeps the bank row out for good.')).toBeVisible();
  await check(ui, `bank-questions-${tag}`);
  await page.getByRole('button', { name: 'Same one' }).click();
  await expect(page.getByText('Matched to your entry.')).toBeVisible();
  await page.getByRole('button', { name: 'Skip' }).click();
  await expect(page.getByText('Nothing needs an answer.')).toBeVisible();
}

async function difference(page: Page, ui: Ui, tag: string) {
  await start(page, {});
  await page.goto('/accounts');
  const line = page.getByRole('button', {
    name: /Bank says \$2,510\.15 · Budget Owl says \$2,480\.15/,
  });
  await expect(line).toBeVisible();
  await expect(line).toHaveAttribute('aria-expanded', 'false');
  await check(ui, `bank-accounts-difference-${tag}`);
  await line.click();
  await expect(line).toHaveAttribute('aria-expanded', 'true');
  await expect(page.getByText('Not at the bank yet, often still pending')).toBeVisible();
  await expect(page.getByRole('link', { name: /Lantern Cafe/ })).toHaveAttribute(
    'href',
    '/transactions?transaction=txn-gap-1',
  );
  await expect(page.getByText("That's the whole difference.")).toBeVisible();
  await check(ui, `bank-accounts-gap-${tag}`);
  await page.getByRole('button', { name: /^Use the bank's balance/ }).click();
  const dialog = page.getByRole('dialog');
  await expect(dialog.getByLabel('Balance at the bank')).toHaveValue('2510.15');
  await expect(dialog).toContainText('Budget Owl has');
  await check(ui, `bank-correct-balance-${tag}`);
  await dialog.getByRole('button', { name: 'Correct balance', exact: true }).click();
  await expect(page.getByText('Balance corrected.')).toBeVisible();
  await expect(page.getByText(/Bank says/)).toHaveCount(0);

  await page.goto('/transactions');
  await expect(page.locator('.ledger').getByText('Synced').first()).toBeVisible();
  await check(ui, `bank-ledger-${tag}`);
}

async function changedAmount(page: Page, ui: Ui, tag: string) {
  await start(page, { questions: true, changedAmount: true });
  await page.goto('/bank-connections/questions');
  await expect(page.getByText("Your $36.00 → bank's $42.00")).toBeVisible();
  await expect(page.getByText("Your $13.99 → bank's $15.99")).toBeVisible();
  await expect(
    page.getByText('It paid a bill, so its amount stays. Change it on the bill first.'),
  ).toBeVisible();
  await expect(page.getByRole('button', { name: 'Same one' })).toHaveCount(1);
  await check(ui, `bank-changed-amount-${tag}`);
}

async function suspended(page: Page, ui: Ui, tag: string) {
  await start(page, { connection: 'restored' });
  await page.goto('/bank-connections');
  await expect(page.getByRole('button', { name: 'Sync now' })).toBeDisabled();
  await expect(page.getByText('Sync now is off while the connection is paused.')).toBeVisible();
  await check(ui, `bank-suspended-${tag}`);
  await page.getByRole('button', { name: 'Resume' }).click();
  await expect(page.getByRole('dialog')).toContainText('can come back');
  await check(ui, `bank-resume-confirm-${tag}`);
  await page.getByRole('dialog').getByRole('button', { name: 'Resume' }).click();
  await expect(page.getByRole('button', { name: 'Sync now' })).toBeEnabled();
}

async function checkIn(page: Page, ui: Ui, tag: string) {
  await start(page, { questions: true });
  await page.goto('/check-in');
  await expect(page.getByRole('heading', { name: 'Needs you' }).first()).toBeVisible();
  await expect(page.getByRole('button', { name: 'Same one' })).toBeVisible();
  // The server counts the bank's questions in the step, so the tag and the heading agree.
  const step = page.locator('#step-whats-new');
  const waiting = (await step.locator('.section-head .tag').innerText()).match(/\d+/)?.[0];
  await expect(step.locator('.step-heading')).toContainText(waiting ?? 'no count');
  await check(ui, `bank-check-in-${tag}`);
  await page.getByRole('button', { name: 'Same one' }).click();
  await expect(page.getByText('Matched to your entry.')).toBeVisible();
  await expect(step.locator('.section-head .tag')).toContainText(`${Number(waiting) - 1}`);
}

/** Rule 28a: the bank's row is already in the balance, and the same money was then typed. */
async function afterwards(page: Page, ui: Ui, tag: string) {
  const calls = await start(page, { questions: true, afterwards: true });
  await page.goto('/bank-connections/questions');
  await expect(page.getByText('You recorded this after the bank brought it in.')).toHaveCount(2);
  await check(ui, `bank-questions-after-${tag}`);
  await page.getByRole('button', { name: "Keep yours, with the bank's details" }).click();
  await expect(page.getByText("Kept yours and removed the bank's copy.")).toBeVisible();
  await page.getByRole('button', { name: "Remove the bank's copy" }).click();
  await expect(page.getByText('Nothing needs an answer.')).toBeVisible();
  expect(
    calls
      .filter((call) => call.path.endsWith('/answer'))
      .map((call) => (call.body as { answer: string }).answer),
  ).toEqual(['SAME', 'SKIP']);
}

/** A new card's opening balance is what the bank shows owed, with no minus to type (#147). */
async function newCard(page: Page, ui: Ui, tag: string) {
  const calls = await start(page, { cardInList: true });
  await page.goto('/bank-connections/bcn-1/accounts');
  const cards = page.locator('app-bank-link-card');
  await expect(cards).toHaveCount(4);
  const card = cards.nth(3);
  await card.getByLabel('Create a new account').check();
  await card.getByLabel('Type').selectOption('CREDIT_CARD');
  const figure = card.getByLabel('Owed when you started');
  await expect(figure).toHaveValue('523.10');
  await expect(card.getByRole('radio', { name: 'Owed', exact: true })).toBeChecked();
  await card.scrollIntoViewIfNeeded();
  await check(ui, `bank-link-card-${tag}`);

  // Another account the bank shows in the black, marked overdrawn without a minus key.
  const savings = cards.nth(1);
  await savings.getByLabel('Create a new account').check();
  await savings.getByLabel('Type').selectOption('CHECKING');
  await expect(savings.getByRole('radio', { name: 'In the black' })).toBeChecked();
  await savings.getByRole('radio', { name: 'Overdrawn' }).check();
  await page.getByRole('button', { name: 'Save links' }).click();
  await expect(page.getByText('Saved.')).toBeVisible();

  const saved = calls.find((one) => one.path.endsWith('/links'))?.body as {
    links: Array<Record<string, unknown>>;
  };
  expect(saved.links).toEqual([
    expect.objectContaining({ type: 'CHECKING', openingBalance: '-800.00' }),
    expect.objectContaining({ type: 'CREDIT_CARD', openingBalance: '-523.10' }),
  ]);
}

async function afterwardsInCheckIn(page: Page, ui: Ui, tag: string) {
  await start(page, { questions: true, afterwards: true });
  await page.goto('/check-in');
  await expect(page.getByRole('button', { name: 'Keep both' }).first()).toBeVisible();
  await check(ui, `bank-check-in-after-${tag}`);
}

for (const theme of ['light', 'dark'] as const) {
  test.describe(`bank connections, ${theme}`, () => {
    test.beforeEach(async ({ page }) => {
      await page.addInitScript((mode) => localStorage.setItem('budget-owl.theme', mode), theme);
    });

    test('connect, link, sync', async ({ page, ui }) => {
      await connectLinkSync(page, ui, theme);
    });
    test('a new card from the bank is asked what it owes', async ({ page, ui }) => {
      await newCard(page, ui, theme);
    });
    test('a row the bank brought in first', async ({ page, ui }) => {
      await afterwards(page, ui, theme);
    });
    test('the check-in asks about a row the bank brought in first', async ({ page, ui }) => {
      await afterwardsInCheckIn(page, ui, theme);
    });
    test('a held question is answered', async ({ page, ui }) => {
      await answer(page, ui, theme);
    });
    test('a balance difference is corrected', async ({ page, ui }) => {
      await difference(page, ui, theme);
    });
    test('a changed amount shows yours and the bank’s', async ({ page, ui }) => {
      await changedAmount(page, ui, theme);
    });
    test('a restored connection is resumed', async ({ page, ui }) => {
      await suspended(page, ui, theme);
    });
    test('the check-in lists the questions', async ({ page, ui }) => {
      await checkIn(page, ui, theme);
    });
  });
}

test.describe('bank connections, other people and other servers', () => {
  test('a viewer reads and presses nothing', async ({ page, ui }) => {
    await start(page, { questions: true }, 'viewer');
    await page.goto('/bank-connections');
    await expect(page.getByText('Harbor Credit Union').first()).toBeVisible();
    for (const name of ['Sync now', 'Disconnect', 'Reconnect', 'Dismiss', 'Connect']) {
      await expect(page.getByRole('button', { name })).toHaveCount(0);
    }
    await check(ui, 'bank-viewer');
    await page.goto('/bank-connections/questions');
    await expect(page.getByText('An owner or member answers these.')).toBeVisible();
    await expect(page.getByRole('button', { name: 'Skip' })).toHaveCount(0);
    await check(ui, 'bank-viewer-questions');
  });

  test('a viewer opens the balance gap and is offered no correction', async ({ page, ui }) => {
    await start(page, {}, 'viewer');
    await page.goto('/accounts');
    await page.getByRole('button', { name: /Bank says \$2,510\.15/ }).click();
    await expect(page.getByRole('link', { name: /Fuel Stop/ })).toBeVisible();
    await expect(page.getByRole('button', { name: /^Use the bank's balance/ })).toHaveCount(0);
    await check(ui, 'bank-viewer-gap');
  });

  test('without a key it says how to turn it on', async ({ page, ui }) => {
    await start(page, { configured: false });
    await page.goto('/bank-connections');
    await expect(page.getByRole('heading', { name: 'Bank connections are off' })).toBeVisible();
    await expect(page.getByRole('button', { name: 'Disconnect' })).toBeVisible();
    await expect(page.getByRole('button', { name: 'Sync now' })).toHaveCount(0);
    await check(ui, 'bank-not-configured');
    await page.getByRole('button', { name: 'Disconnect' }).click();
    await expect(page.getByRole('dialog')).toContainText('disable the token at SimpleFIN');
    await check(ui, 'bank-disconnect-confirm');
  });

  test('a member without a key is told who to ask', async ({ page, ui }) => {
    await start(page, { configured: false }, 'member');
    await page.goto('/bank-connections');
    await expect(page.getByText('Ask whoever runs your Budget Owl server')).toBeVisible();
    await expect(page.getByText('upgrade.sh')).toHaveCount(0);
    await check(ui, 'bank-not-configured-member');
  });

  test('moving synced rows names the account, and is not offered into a bank-opened one', async ({
    page,
    ui,
  }) => {
    await start(page, { connection: 'none' });
    await page.goto('/bank-connections');
    await page.getByLabel('SimpleFIN setup token').fill('aW52ZW50ZWQ=');
    await page.getByRole('button', { name: 'Connect', exact: true }).click();
    const card = page.locator('app-bank-link-card').nth(1);
    await card.getByLabel('Link to an existing account').check();
    const account = card.getByLabel('Account', { exact: true });
    await account.selectOption('acc-0002');
    await expect(
      card.getByLabel('Move rows already synced from this bank account into Emergency Fund'),
    ).toBeVisible();
    await check(ui, 'bank-move-rows');

    await account.selectOption('acc-0003');
    await expect(card.getByText('Move rows already synced')).toHaveCount(0);
    await expect(card.getByLabel('Sync from')).toHaveValue('2026-08-25');
    await expect(card.getByLabel('Sync from')).toHaveAttribute('min', '2026-08-25');
    await check(ui, 'bank-opened-account');

    await card.getByLabel('Sync from').fill('2026-08-01');
    await page.route('**/api/bank-connections/bcn-1/links', (route) =>
      route.fulfill({
        status: 400,
        contentType: 'application/problem+json',
        body: JSON.stringify({
          status: 400,
          code: 'sync-from-before-opening',
          params: { field: 'syncFrom', openedFromBankOn: '2026-08-25' },
        }),
      }),
    );
    await page.getByRole('button', { name: 'Save links' }).click();
    await expect(card.getByRole('alert')).toContainText('Choose Aug 25, 2026 or later');
    await check(ui, 'bank-sync-from-too-early');
  });

  test('Sync now is held, with when, before anything is refused', async ({ page, ui }) => {
    const calls = await start(page, { limited: true });
    await page.goto('/bank-connections');
    await expect(page.getByRole('button', { name: 'Sync now' })).toBeDisabled();
    await expect(page.getByText(/4 times a day, 15 minutes apart. Next: /)).toBeVisible();
    await check(ui, 'bank-limited');
    expect(calls.filter((call) => call.path.endsWith('/sync'))).toEqual([]);
  });

  test('rows a move left behind are listed with why', async ({ page, ui }) => {
    await start(page, { leftBehind: true });
    await page.goto('/bank-connections/bcn-1/accounts');
    await page
      .locator('app-bank-link-card')
      .nth(0)
      .getByLabel('Link to an existing account')
      .check();
    await page.getByRole('button', { name: 'Save links' }).click();
    await expect(
      page.getByRole('heading', { name: 'Some rows stayed where they were' }),
    ).toBeVisible();
    await expect(page.getByText('Already reconciled')).toBeVisible();
    await check(ui, 'bank-rows-not-moved');
  });

  test('Home counts the bank questions on its check-in card', async ({ page, ui }) => {
    await start(page, { questions: true });
    await page.goto('/home');
    await expect(page.locator('app-check-in-prompt')).toContainText('waiting on you.');
    await check(ui, 'bank-home-check-in');
  });

  test('replacing somebody else’s connection is confirmed first', async ({ page, ui }) => {
    await start(page, { connection: 'someoneElses' });
    await page.goto('/bank-connections');
    await page.getByRole('button', { name: 'Reconnect' }).click();
    await expect(page.getByRole('dialog')).toContainText(
      'This replaces their SimpleFIN connection with yours.',
    );
    await check(ui, 'bank-takeover-confirm');
    await page.getByRole('dialog').getByRole('button', { name: 'Reconnect' }).click();
    await expect(page.getByLabel('SimpleFIN setup token')).toBeVisible();
  });

  test('a linked account cannot be deleted until unlinked', async ({ page, ui }) => {
    await start(page, { refuseDelete: true });
    await page.goto('/accounts');
    // Berlin Savings is empty, so Delete is offered; the server still refuses a linked account.
    await page.getByRole('button', { name: /^Delete Berlin Savings/ }).click();
    await page.getByRole('dialog').getByRole('button', { name: 'Delete' }).click();
    await expect(
      page.getByText('Unlink it from the bank first, in Bank connections.'),
    ).toBeVisible();
    await check(ui, 'bank-delete-refused');
    await page.getByRole('link', { name: 'Open Bank connections' }).click();
    await expect(page).toHaveURL(/\/bank-connections$/);
  });

  test('an older server shows nothing of the bank', async ({ page, ui }) => {
    await page.clock.setFixedTime(new Date('2026-08-20T12:00:00Z'));
    await mockApi(page, { session: 'owner' });
    await page.goto('/accounts');
    await expect(page.getByText('Everyday Checking').first()).toBeVisible();
    await expect(page.locator('app-bank-balance-note')).toHaveCount(0);
    await page.goto('/check-in');
    await expect(page.getByRole('heading', { level: 1 })).toBeVisible();
    await expect(page.getByText('Same one')).toHaveCount(0);
    await page.goto('/bank-connections');
    await expect(page.getByText('Update your Budget Owl server')).toBeVisible();
    await check(ui, 'bank-older-server');
  });
});
