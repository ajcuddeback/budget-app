import type { Page } from '@playwright/test';
import { openRow } from '../../helpers/ledger.js';
import { mockApi, type MockSession } from '../../helpers/mock-api.js';
import { DEBT_API } from '../../fixtures/debt-api.generated.js';
import { mockBank, type BankOptions } from '../../helpers/mock-bank.js';
import { expect, test } from '../../helpers/ui-test.js';
import { openAccountMenu } from '../../helpers/account-menu.js';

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
  await cards.nth(0).getByLabel('Use it as').selectOption('LINK');
  await cards.nth(1).getByLabel('Use it as').selectOption('CREATE');
  await cards.nth(1).getByLabel('Type').selectOption('SAVINGS');
  await expect(page.getByText('Vaults not listed?')).toBeVisible();
  await check(ui, `bank-link-accounts-${tag}`);
  await page.getByRole('button', { name: 'Save links' }).click();

  await expect(page.getByText('Saved.')).toBeVisible();
  await page.getByRole('button', { name: 'Check now' }).click();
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
  await expect(page.getByRole('heading', { name: 'Needs you', level: 1 })).toBeVisible();
  await expect(page.getByRole('button', { name: 'Same one' })).toHaveCount(1);
  await expect(page.getByText('Skip keeps the bank row out for good.')).toBeVisible();
  await check(ui, `bank-questions-${tag}`);
  await page.getByRole('button', { name: 'Same one' }).click();
  await expect(page.getByText('Matched to your entry.')).toBeVisible();
  // Skip is for good, so it asks once more.
  await page.getByRole('button', { name: 'Skip for good' }).click();
  await page.getByRole('button', { name: 'Yes, skip it' }).click();
  await expect(page.getByText('Everything else is handled.')).toBeVisible();
}

async function difference(page: Page, ui: Ui, tag: string) {
  await start(page, {});
  await page.goto('/accounts');
  const line = page.getByRole('button', {
    name: /Your bank says \$2,510\.15, which is \$30\.00 more\./,
  });
  await expect(line).toBeVisible();
  await expect(line).toHaveAttribute('aria-expanded', 'false');
  await check(ui, `bank-accounts-difference-${tag}`);
  await line.click();
  await expect(line).toHaveAttribute('aria-expanded', 'true');
  await expect(page.getByText("2 charges you have aren't at the bank yet.")).toBeVisible();
  await expect(page.getByRole('link', { name: /Lantern Cafe/ })).toHaveAttribute(
    'href',
    '/transactions?transaction=txn-gap-1',
  );
  await expect(page.getByText("That's the whole difference.")).toBeVisible();
  await check(ui, `bank-accounts-gap-${tag}`);
  await page.getByRole('button', { name: /^Use the bank's balance/ }).click();
  const dialog = page.getByRole('dialog');
  await expect(dialog.getByLabel('Balance at the bank')).toHaveValue('2510.15');
  await expect(dialog).toContainText('Nightjar Budget has');
  await check(ui, `bank-correct-balance-${tag}`);
  await dialog.getByRole('button', { name: 'Correct balance', exact: true }).click();
  await expect(page.getByText('Balance corrected.')).toBeVisible();
  await expect(page.getByText(/Your bank says/)).toHaveCount(0);

  await page.goto('/transactions');
  // A synced row says where it came from in its detail panel (the row's badge is drawn, not said).
  const panel = await openRow(page, 'Greenfield Market, minus $92.15');
  await expect(panel.getByText(/^Synced from your bank · checked /)).toBeVisible();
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
  await expect(page.getByRole('button', { name: 'Check now' })).toBeDisabled();
  await expect(page.getByTestId('bank-status')).toHaveText('Paused');
  await expect(page.getByText('Check now is off while the connection is paused.')).toBeVisible();
  await check(ui, `bank-suspended-${tag}`);
  await page.getByRole('button', { name: 'Resume' }).click();
  await expect(page.getByRole('dialog')).toContainText('can come back');
  await check(ui, `bank-resume-confirm-${tag}`);
  await page.getByRole('dialog').getByRole('button', { name: 'Resume' }).click();
  await expect(page.getByRole('button', { name: 'Check now' })).toBeEnabled();
}

async function checkIn(page: Page, ui: Ui, tag: string) {
  await start(page, { questions: true });
  await page.goto('/check-in');
  await expect(page.getByRole('heading', { name: 'Needs you' }).first()).toBeVisible();
  await expect(page.getByRole('button', { name: 'Same one' })).toBeVisible();
  // The server counts the bank's questions in the step, so the tag and the heading agree.
  const step = page.locator('#step-whats-new');
  // The status chip sits beside the step's heading (#180), which now carries the count itself.
  const status = step.locator('.section-head app-chip');
  const waiting = (await status.innerText()).match(/\d+/)?.[0];
  await expect(step.getByRole('heading', { level: 2 })).toContainText(waiting ?? 'no count');
  await check(ui, `bank-check-in-${tag}`);
  await page.getByRole('button', { name: 'Same one' }).click();
  await expect(page.getByText('Matched to your entry.')).toBeVisible();
  await expect(status).toContainText(`${Number(waiting) - 1}`);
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
  await page.getByRole('button', { name: 'Yes, skip it' }).click();
  await expect(page.getByText('Everything else is handled.')).toBeVisible();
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
  await card.getByLabel('Use it as').selectOption('CREATE');
  await card.getByLabel('Type').selectOption('CREDIT_CARD');
  const figure = card.getByLabel('Owed when you started');
  await expect(figure).toHaveValue('523.10');
  await expect(card.getByRole('radio', { name: 'I owe this', exact: true })).toBeChecked();
  await card.scrollIntoViewIfNeeded();
  await check(ui, `bank-link-card-${tag}`);

  // Another account the bank shows with money in it, marked below zero without a minus key.
  const savings = cards.nth(1);
  await savings.getByLabel('Use it as').selectOption('CREATE');
  await savings.getByLabel('Type').selectOption('CHECKING');
  await expect(savings.getByRole('radio', { name: 'Money in it' })).toBeChecked();
  await savings.getByRole('radio', { name: 'Below zero (overdrawn)' }).check();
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

/**
 * As {@link check}, for a page whose one `502` is the answer under test: that answer is taken out
 * of what the harness saw, and anything else still fails.
 */
async function checkRefused(ui: Ui, label: string, path: string) {
  const expected = (entry: string) =>
    entry === 'Failed to load resource: the server responded with a status of 502 (Bad Gateway)' ||
    entry.endsWith(path);
  for (const list of [ui.consoleErrors, ui.failedRequests]) {
    const kept = list.filter((entry) => !expected(entry));
    expect(list.length - kept.length, 'the 502 under test').toBeGreaterThan(0);
    list.splice(0, list.length, ...kept);
  }
  await check(ui, label);
}

/** Rule 33a: Link accounts says why SimpleFIN failed, and what to do when it sent nothing. */
async function linkUnreadable(page: Page, ui: Ui, tag: string) {
  await start(page, { listFailure: 'provider-unreadable' });
  await page.goto('/bank-connections/bcn-1/accounts');
  await expect(page.getByText("Nightjar couldn't read SimpleFIN's answer.")).toBeVisible();
  await expect(page.getByText(/Connect a bank there first/)).toBeVisible();
  await expect(page.getByRole('button', { name: 'Try again' })).toBeVisible();
  await checkRefused(
    ui,
    `bank-link-unreadable-${tag}`,
    '/api/bank-connections/bcn-1/provider-accounts',
  );
}

async function linkPayment(page: Page, ui: Ui, tag: string) {
  await start(page, { listFailure: 'provider-payment-required' });
  await page.goto('/bank-connections/bcn-1/accounts');
  await expect(page.getByText(/SimpleFIN says your subscription needs attention/)).toBeVisible();
  await expect(page.getByText(/Connect a bank there/)).toHaveCount(0);
  await checkRefused(
    ui,
    `bank-link-payment-${tag}`,
    '/api/bank-connections/bcn-1/provider-accounts',
  );
}

async function linkEmpty(page: Page, ui: Ui, tag: string) {
  await start(page, { emptyList: true });
  await page.goto('/bank-connections/bcn-1/accounts');
  await expect(page.getByText(/No accounts from SimpleFIN yet/)).toBeVisible();
  await expect(page.getByText(/From SimpleFIN at/)).toBeVisible();
  await expect(page.getByRole('button', { name: 'Refresh' })).toBeVisible();
  await expect(page.getByText(/You have no financial institutions connected yet\./)).toBeVisible();
  await check(ui, `bank-link-empty-${tag}`);
}

async function lastFailure(page: Page, ui: Ui, tag: string) {
  await start(page, { lastFailure: { reason: 'PROVIDER_ERROR', httpStatus: 503 } });
  await page.goto('/bank-connections');
  await expect(
    page.getByText('Last attempt failed: SimpleFIN answered with error 503.'),
  ).toBeVisible();
  await check(ui, `bank-last-failure-${tag}`);
}

/** #165: a bank loan is one more choice, kept as a debt; the connection lists it. */
async function trackLoan(page: Page, ui: Ui, tag: string) {
  const calls = await start(page, { loans: true });
  await page.goto('/bank-connections/bcn-1/accounts');
  const loan = page.locator('app-bank-link-card').nth(3);
  await loan.getByLabel('Use it as').selectOption('LOAN');
  await expect(loan.getByLabel('Monthly payment')).toBeVisible();
  await loan.getByLabel('Interest rate (APR %)').fill('6.4');
  await loan.getByLabel('Monthly payment').fill('342');
  await loan.scrollIntoViewIfNeeded();
  await check(ui, `bank-link-loan-${tag}`);
  await page.getByRole('button', { name: 'Save links' }).click();
  await expect(page.getByText('Saved.')).toBeVisible();
  const saved = calls.find((one) => one.path.endsWith('/links'))?.body as {
    links: Array<Record<string, unknown>>;
  };
  expect(saved.links).toEqual([
    {
      accountKey: 'f'.repeat(64),
      action: 'LOAN',
      name: 'Auto Loan (5512)',
      debtType: 'PERSONAL_LOAN',
      apr: '6.4',
      minimumPayment: '342',
    },
  ]);
}

async function loanListed(page: Page, ui: Ui, tag: string) {
  await start(page, { loanLinked: true });
  await page.goto('/bank-connections');
  await expect(page.getByText('Car loan')).toBeVisible();
  await expect(page.getByText('Linked · balance only')).toBeVisible();
  await check(ui, `bank-loan-listed-${tag}`);

  // The debt it keeps says the day of the bank's figure and, apart, the last check (#174).
  await page.route('**/api/debts/deb-0002', (route) => route.fulfill({ json: keptByTheBank() }));
  await page.goto('/debt-plan/deb-0002');
  await expect(page.getByText("Your bank's latest figure is from Aug 19, 2026")).toBeVisible();
  await expect(page.getByText('Checked with your bank today at')).toBeVisible();
  await check(ui, `bank-loan-debt-${tag}`);
}

/** The demo's Car loan as the server answers once a bank loan keeps it (rule 32b, #174). */
function keptByTheBank(): unknown {
  const detail = structuredClone(DEBT_API['GET /api/debts/deb-0002']) as {
    debt: Record<string, unknown>;
  };
  detail.debt['balanceSource'] = 'LINKED_STATEMENT';
  detail.debt['balanceAsOf'] = '2026-08-19';
  detail.debt['bankCheck'] = { checkedAt: '2026-08-20T09:15:00Z', failing: false };
  return detail;
}

/** #184, rule 33g: one status line per account, pending at the bank, and the 32c warning. */
async function status184(page: Page, ui: Ui, tag: string) {
  const calls = await start(page, { bankStatus184: true });
  await page.goto('/accounts');
  await expect(page.getByRole('link', { name: '2 new transactions from your bank' })).toBeVisible();
  await expect(
    page.getByText('Filed under Aug 14, 2026 to Aug 16, 2026, the dates the bank gave them.'),
  ).toBeVisible();
  await expect(
    page.getByText("Harbor Credit Union hasn't sent anything new since Aug 18, 2026."),
  ).toBeVisible();
  await check(ui, `bank-184-accounts-${tag}`);
  // The Travel Card's 12 pending charges (ten listed, then "And 2 more") are on its own tab (0.9.1).
  await page.getByRole('tab', { name: 'Credit cards' }).click();
  await expect(page.getByText('And 2 more.')).toBeVisible();
  await page.getByRole('tab', { name: 'Cash & savings' }).click();

  await page.getByRole('button', { name: /bank says \$2,485\.40/ }).click();
  await expect(page.getByText('Pending charges explain -$24.75.')).toBeVisible();
  await expect(page.getByText('Together, these are the whole difference.')).toBeVisible();
  await check(ui, `bank-184-gap-${tag}`);

  await page.getByRole('button', { name: /^Use the bank's balance/ }).click();
  await expect(page.getByText('3 charges are still pending at the bank.')).toBeVisible();
  await check(ui, `bank-184-warning-${tag}`);
  await page.getByRole('button', { name: 'Cancel' }).click();
  await expect(page.getByText('3 charges are still pending at the bank.')).toHaveCount(0);

  await page.goto('/bank-connections');
  await expect(
    page.getByText("Harbor Credit Union hasn't sent anything new since Aug 18, 2026."),
  ).toBeVisible();
  await check(ui, `bank-184-connections-${tag}`);
  expect(calls.some((call) => call.path === '/api/bank-pending')).toBe(true);
}

async function card184(page: Page, ui: Ui, tag: string) {
  await start(page, { bankStatus184: true });
  await page.goto('/accounts/acc-0003/card');
  await expect(
    page.getByText(
      "4 bank rows from before Aug 1, 2026 were left out because you'd recorded up to then.",
    ),
  ).toBeVisible();
  await expect(page.getByRole('link', { name: 'Change Sync from' })).toBeVisible();
  await expect(page.getByText('Not in your balance until they post.')).toBeVisible();
  await check(ui, `bank-184-card-${tag}`);
}

async function new184(page: Page, ui: Ui, tag: string) {
  const calls = await start(page, { bankStatus184: true });
  await page.goto('/transactions?accountId=acc-0001&newFromBank=1');
  const chip = page.getByTestId('new-from-bank-filter');
  await expect(chip).toBeVisible();
  await expect(chip).toHaveAttribute('aria-pressed', 'true');
  // Each new row says New beside its payee, and its name says so to a screen reader.
  await expect(page.getByTestId('new-from-bank')).toHaveCount(2);
  await expect(
    page.locator('.ledger').getByRole('button', { name: /, New from your bank$/ }),
  ).toHaveCount(2);
  await expect
    .poll(() => calls.filter((call) => call.path === '/api/bank-rows/seen').length)
    .toBe(1);
  expect(calls.find((call) => call.path === '/api/bank-rows/seen')?.body).toEqual({
    through: '2026-08-20T06:01:00Z',
  });
  await check(ui, `bank-184-transactions-${tag}`);
  // A toggle, as on the phone: off shows the whole ledger, and it stays to turn back on.
  await chip.click();
  await expect(chip).toHaveAttribute('aria-pressed', 'false');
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
    test('link accounts says it could not read SimpleFIN', async ({ page, ui }) => {
      await linkUnreadable(page, ui, theme);
    });
    test('link accounts says SimpleFIN wants payment', async ({ page, ui }) => {
      await linkPayment(page, ui, theme);
    });
    test('link accounts says SimpleFIN sent no accounts', async ({ page, ui }) => {
      await linkEmpty(page, ui, theme);
    });
    test('a bank loan is tracked as a debt', async ({ page, ui }) => {
      await trackLoan(page, ui, theme);
    });
    test('the Banks page lists a loan from the bank', async ({ page, ui }) => {
      await loanListed(page, ui, theme);
    });
    test('an account says what its bank has pending, new and quiet (#184)', async ({
      page,
      ui,
    }) => {
      await status184(page, ui, theme);
    });
    test('a card page lists what its bank has pending (#184)', async ({ page, ui }) => {
      await card184(page, ui, theme);
    });
    test('new rows from the bank are marked in Transactions (#184)', async ({ page, ui }) => {
      await new184(page, ui, theme);
    });
    test('the Banks page says why the last attempt failed', async ({ page, ui }) => {
      await lastFailure(page, ui, theme);
    });
  });
}

test.describe('bank connections, other people and other servers', () => {
  test('a viewer reads and presses nothing', async ({ page, ui }) => {
    await start(page, { questions: true }, 'viewer');
    await page.goto('/bank-connections');
    await expect(page.getByRole('heading', { name: 'SimpleFIN Bridge' })).toBeVisible();
    for (const name of [
      'Check now',
      'Disconnect',
      'Reconnect',
      'Dismiss',
      'Connect',
      'Link another bank',
      'Update the balance',
    ]) {
      await expect(page.getByRole('button', { name })).toHaveCount(0);
    }
    await check(ui, 'bank-viewer');
    await page.goto('/bank-connections/questions');
    await expect(page.getByText('An owner or member answers these.')).toBeVisible();
    await expect(page.getByRole('button', { name: 'Skip' })).toHaveCount(0);
    await check(ui, 'bank-viewer-questions');
  });

  test('a viewer reads every #184 line and is offered no correction', async ({ page, ui }) => {
    await start(page, { bankStatus184: true }, 'viewer');
    await page.goto('/accounts');
    await expect(
      page.getByRole('link', { name: '2 new transactions from your bank' }),
    ).toBeVisible();
    await expect(page.getByText('Not in your balance until they post.').first()).toBeVisible();
    await page.getByRole('button', { name: /bank says \$2,485\.40/ }).click();
    await expect(page.getByText('Together, these are the whole difference.')).toBeVisible();
    await expect(page.getByRole('button', { name: /^Use the bank's balance/ })).toHaveCount(0);
    await check(ui, 'bank-184-viewer');
  });

  test('a viewer opens the balance gap and is offered no correction', async ({ page, ui }) => {
    await start(page, {}, 'viewer');
    await page.goto('/accounts');
    await page.getByRole('button', { name: /Your bank says \$2,510\.15/ }).click();
    await expect(page.getByRole('link', { name: /Fuel Stop/ })).toBeVisible();
    await expect(page.getByRole('button', { name: /^Use the bank's balance/ })).toHaveCount(0);
    await check(ui, 'bank-viewer-gap');
  });

  test('without a usable key it says why in one sentence', async ({ page, ui }) => {
    await start(page, { configured: false });
    await page.goto('/bank-connections');
    await expect(
      page.getByText(
        'Bank connections can’t be used until this server can make its key; its log says why.',
      ),
    ).toBeVisible();
    await expect(page.getByText('BUDGETOWL_CONNECTIONS_KEY')).toHaveCount(0);
    await expect(page.getByRole('button', { name: 'Disconnect' })).toBeVisible();
    await expect(page.getByRole('button', { name: 'Check now' })).toHaveCount(0);
    await check(ui, 'bank-not-configured');
    await page.getByRole('button', { name: 'Disconnect' }).click();
    await expect(page.getByRole('dialog')).toContainText('disable the token at SimpleFIN');
    await check(ui, 'bank-disconnect-confirm');
  });

  test('switched off in Admin, one sentence says so and names Admin (#158)', async ({
    page,
    ui,
  }) => {
    const calls = await start(page, { enabled: false });
    await page.goto('/bank-connections');
    await expect(
      page.getByText('Bank connections are off until you turn them on in Admin.'),
    ).toBeVisible();
    await expect(page.getByRole('button', { name: 'Disconnect' })).toBeVisible();
    await expect(page.getByRole('button', { name: 'Check now' })).toHaveCount(0);
    await expect(page.getByLabel('SimpleFIN setup token')).toHaveCount(0);
    await check(ui, 'bank-switched-off');
    expect(calls.filter((c) => c.method !== 'GET')).toEqual([]);
  });

  test('switched off, a member is told who can turn them on', async ({ page, ui }) => {
    await start(page, { enabled: false }, 'member');
    await page.goto('/bank-connections');
    await expect(
      page.getByText('Bank connections are off until whoever runs your server turns them on.'),
    ).toBeVisible();
    await check(ui, 'bank-switched-off-member');
  });

  test('a member without a key is told who can turn them on', async ({ page, ui }) => {
    await start(page, { configured: false }, 'member');
    await page.goto('/bank-connections');
    await expect(page.getByText('until whoever runs your server turns them on')).toBeVisible();
    await expect(page.getByText('upgrade.sh')).toHaveCount(0);
    await expect(page.getByText('BUDGETOWL_CONNECTIONS_KEY')).toHaveCount(0);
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
    await card.getByLabel('Use it as').selectOption('LINK');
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

  test('opening Banks never asks the bank for its accounts, and lists those kept by hand', async ({
    page,
    ui,
  }) => {
    const calls = await start(page, {});
    await page.goto('/bank-connections');
    await expect(page.getByRole('heading', { name: 'SimpleFIN Bridge' })).toBeVisible();
    await expect(page.getByRole('heading', { name: 'Kept by hand' })).toBeVisible();
    await expect(page.getByRole('link', { name: 'Link more accounts' })).toBeVisible();
    expect(calls.filter((call) => call.path.endsWith('/provider-accounts'))).toEqual([]);
    await check(ui, 'bank-kept-by-hand');
  });

  test('Check now is held, with when, before anything is refused', async ({ page, ui }) => {
    const calls = await start(page, { limited: true });
    await page.goto('/bank-connections');
    await expect(page.getByRole('button', { name: 'Check now' })).toBeDisabled();
    await expect(page.getByText(/4 times a day, 15 minutes apart. Next: /)).toBeVisible();
    await check(ui, 'bank-limited');
    expect(calls.filter((call) => call.path.endsWith('/sync'))).toEqual([]);
  });

  test('rows a move left behind are listed with why', async ({ page, ui }) => {
    await start(page, { leftBehind: true });
    await page.goto('/bank-connections/bcn-1/accounts');
    await page.locator('app-bank-link-card').nth(0).getByLabel('Use it as').selectOption('LINK');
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
    await openAccountMenu(page, 'Berlin Savings');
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
    await expect(page.getByText('Update your Nightjar Budget server')).toBeVisible();
    await check(ui, 'bank-older-server');
  });
});
