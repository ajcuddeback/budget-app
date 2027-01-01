import { expect, test } from '../../helpers/doc-capture.js';
import { mockApi, type MockSession } from '../../helpers/mock-api.js';
import { DEBT_API } from '../../fixtures/debt-api.generated.js';
import { mockBank, type BankOptions } from '../../helpers/mock-bank.js';
import type { Page } from '@playwright/test';
import { formDialog, ledger, openLedger, openRow } from '../../helpers/ledger.js';

/**
 * Screens for the bank connection guides. The bank and every figure are invented
 * (`helpers/mock-bank.ts`, ADR-0013). Runs on the frozen demo day, 20 August 2026.
 */

test.beforeEach(async ({ page }) => {
  await page.setViewportSize({ width: 1280, height: 720 });
  await page.clock.setFixedTime(new Date('2026-08-20T12:00:00Z'));
});

// The `doc` fixture installs its own mocks when a test starts, so ours go in after it.
async function stage(page: Page, bank: BankOptions, session: MockSession = 'owner') {
  await mockApi(page, { session, balanceCorrection: 'demo' });
  await mockBank(page, bank);
}

test('@doc bank connect', async ({ page, doc }) => {
  doc.guide('connect-your-bank');
  await stage(page, { connection: 'none', acknowledged: false });
  await page.goto('/bank-connections');
  await expect(page.getByRole('heading', { name: 'Before you connect' })).toBeVisible();
  await doc.capture(
    'notice',
    'Bank connections with the Before you connect notice and the Banks tab of Settings.',
    {
      highlight: page
        .getByRole('navigation', { name: 'Settings pages' })
        .getByRole('link', { name: 'Banks', exact: true }),
      step: 1,
    },
  );
  await page.getByLabel('I understand').check();
  await doc.capture('continue', 'I understand ticked, ready for Continue.', {
    highlight: page.getByRole('button', { name: 'Continue' }),
    step: 3,
  });
  await page.getByRole('button', { name: 'Continue' }).click();
  await page.getByLabel('SimpleFIN setup token').fill('aW52ZW50ZWQ=');
  await doc.capture('token', 'The SimpleFIN setup token field, showing dots, and Connect.', {
    highlight: page.getByRole('button', { name: 'Connect', exact: true }),
    step: 6,
  });
});

test('@doc bank off', async ({ page, doc }) => {
  doc.guide('connect-your-bank');
  await stage(page, { enabled: false, connection: 'none' });
  await page.goto('/bank-connections');
  await expect(
    page.getByText('Bank connections are off until you turn them on in Admin.'),
  ).toBeVisible();
  await doc.capture('off', 'Bank connections saying they are off until you turn them on in Admin.');
});

test('@doc bank link', async ({ page, doc }) => {
  doc.guide('link-your-bank-accounts');
  await stage(page, { connection: 'none' });
  await page.goto('/bank-connections');
  await page.getByLabel('SimpleFIN setup token').fill('aW52ZW50ZWQ=');
  await page.getByRole('button', { name: 'Connect', exact: true }).click();
  const cards = page.locator('app-bank-link-card');
  await expect(cards).toHaveCount(3);
  await doc.capture('list', "Link accounts, listing the bank accounts with Don't sync chosen.");

  await cards.nth(0).getByLabel('Use it as').selectOption('LINK');
  await doc.capture(
    'existing',
    'Checking with Use it as set to An existing account, then Account and Sync from.',
    {
      focus: cards.nth(0),
    },
  );
  await cards.nth(0).getByLabel('Sync from').fill('2026-07-01');
  await doc.capture(
    'earlier',
    'An earlier Sync from date, with the warning about the opening balance.',
    {
      focus: cards.nth(0),
    },
  );
  await cards.nth(0).getByLabel('Sync from').fill('2026-08-21');

  await cards.nth(1).getByLabel('Use it as').selectOption('CREATE');
  await cards.nth(1).getByLabel('Type').selectOption('SAVINGS');
  await doc.capture(
    'create',
    'Holiday Savings with Use it as set to A new account: Name, Type, Last four and Opening balance.',
    {
      focus: cards.nth(1),
    },
  );
  await cards.nth(2).scrollIntoViewIfNeeded();
  await doc.capture(
    'nocurrency',
    'A bank account in a currency Nightjar Budget does not hold, and Save links.',
    {
      highlight: page.getByRole('button', { name: 'Save links' }),
      step: 8,
    },
  );
});

test('@doc bank link failed', async ({ page, doc }) => {
  doc.guide('link-your-bank-accounts');
  await stage(page, { listFailure: 'provider-unreadable' });
  await page.goto('/bank-connections/bcn-1/accounts');
  await expect(page.getByText(/couldn't read SimpleFIN's answer/)).toBeVisible();
  await doc.capture(
    'unreadable',
    "Link accounts saying Nightjar couldn't read SimpleFIN's answer, with a Try again button.",
  );
});

test('@doc bank link empty', async ({ page, doc }) => {
  doc.guide('link-your-bank-accounts');
  await stage(page, { emptyList: true });
  await page.goto('/bank-connections/bcn-1/accounts');
  await expect(page.getByText(/No accounts from SimpleFIN yet/)).toBeVisible();
  await doc.capture(
    'empty',
    "Link accounts saying No accounts from SimpleFIN yet, with SimpleFIN's own message under it.",
  );
});

test('@doc bank last failure', async ({ page, doc }) => {
  doc.guide('sync-your-bank-and-check-balances');
  await stage(page, { lastFailure: { reason: 'PAYMENT_REQUIRED', httpStatus: 402 } });
  await page.goto('/bank-connections');
  await expect(page.getByText(/Last attempt failed/)).toBeVisible();
  await doc.capture(
    'last-failure',
    'A connection saying Last attempt failed: SimpleFIN says your subscription needs attention.',
  );
});

test('@doc bank loan', async ({ page, doc }) => {
  doc.guide('track-a-loan-from-your-bank');
  await stage(page, { loans: true });
  await page.goto('/bank-connections/bcn-1/accounts');
  const cards = page.locator('app-bank-link-card');
  await expect(cards).toHaveCount(4);
  const loan = cards.nth(3);
  await loan.getByLabel('Use it as').selectOption('LOAN');
  await loan.getByLabel('Debt', { exact: true }).selectOption('deb-0002');
  await doc.capture(
    'existing',
    'Auto Loan (5512) with Use it as set to A loan, and Car loan chosen.',
    {
      focus: loan,
    },
  );
  await loan.getByLabel('Debt', { exact: true }).selectOption('');
  await expect(loan.getByLabel('Monthly payment')).toBeVisible();
  await doc.capture(
    'new',
    'A loan with A new debt chosen: Debt name, Type set to Personal loan, Interest rate and Monthly payment.',
    { focus: loan },
  );
});

test('@doc bank loan linked', async ({ page, doc }) => {
  doc.guide('track-a-loan-from-your-bank');
  await stage(page, { loanLinked: true });
  await page.goto('/bank-connections');
  await expect(page.getByText('Linked · balance only')).toBeVisible();
  await doc.capture(
    'connection',
    'Accounts from this bank lists Car loan, Linked · balance only.',
    { fullPage: true },
  );
  await page.route('**/api/debts/deb-0002', (route) => {
    const detail = structuredClone(DEBT_API['GET /api/debts/deb-0002']) as {
      debt: Record<string, unknown>;
    };
    detail.debt['balanceSource'] = 'LINKED_STATEMENT';
    // Checked this morning; the bank's figure is from today too, so one line says both (#174).
    detail.debt['bankCheck'] = { checkedAt: '2026-08-20T09:15:00Z', failing: false };
    return route.fulfill({ json: detail });
  });
  await page.goto('/debt-plan/deb-0002');
  await expect(page.getByText('Checked with your bank today at')).toBeVisible();
  await doc.capture('debt', 'Car loan saying Checked with your bank today at 9:15 AM.', {
    focus: page.locator('section[aria-labelledby="balance-heading"]'),
  });
});

test('@doc bank relink', async ({ page, doc }) => {
  doc.guide('link-your-bank-accounts');
  await stage(page, { linkedList: true, leftBehind: true });
  await page.goto('/bank-connections/bcn-1/accounts');
  const card = page.locator('app-bank-link-card').nth(0);
  await card.getByLabel('Use it as').selectOption('SKIP');
  await doc.capture(
    'unlink',
    "A linked account with Use it as set to Don't sync, saying synced transactions stay.",
    {
      focus: card,
    },
  );
  await card.getByLabel('Use it as').selectOption('LINK');
  await card.getByLabel('Account', { exact: true }).selectOption({ label: 'Joint Checking' });
  const move = card.getByLabel(/Move rows already synced/);
  await move.check();
  await doc.capture(
    'move',
    'A link changed to another account, with Move rows already synced ticked.',
    {
      focus: card,
    },
  );
  const second = page.locator('app-bank-link-card').nth(1);
  await second.getByLabel('Use it as').selectOption('LINK');
  await second.getByLabel('Account', { exact: true }).selectOption({ label: 'Rainy Day Savings' });
  await expect(second).toContainText("Opened with the bank's balance");
  await doc.capture(
    'opened',
    'An account opened with the bank balance: no move tick box, and a note that earlier rows are in it.',
    { focus: second },
  );
  await second.getByLabel('Use it as').selectOption('SKIP');
  await page.getByRole('button', { name: 'Save links' }).click();
  await expect(
    page.getByRole('heading', { name: 'Some rows stayed where they were' }),
  ).toBeVisible();
  await doc.capture('notmoved', 'Some rows stayed where they were, each with why.');
});

test('@doc bank sync', async ({ page, doc }) => {
  doc.guide('sync-your-bank-and-check-balances');
  await stage(page, { connection: 'someoneElses' });
  await page.goto('/bank-connections');
  const sync = page.getByRole('button', { name: 'Check now' });
  await expect(sync).toBeVisible();
  await doc.capture(
    'card',
    'The SimpleFIN Bridge card showing Working, when it was last checked, when it is checked next, how old the bank’s own data is, Check now, and the accounts from this bank.',
    {
      highlight: sync,
      step: 2,
    },
  );
});

test('@doc bank problems', async ({ page, doc }) => {
  doc.guide('sync-your-bank-and-check-balances');
  await stage(page, {});
  await page.goto('/bank-connections');
  await expect(page.getByTestId('bank-status')).toHaveText("Can't reach the bank");
  await doc.capture(
    'problems',
    "The SimpleFIN Bridge card showing Can't reach the bank, a message from SimpleFIN and a row that could not be read.",
    {
      fullPage: true,
    },
  );
});

test('@doc bank limited', async ({ page, doc }) => {
  doc.guide('sync-your-bank-and-check-balances');
  await stage(page, { limited: true });
  await page.goto('/bank-connections');
  await expect(page.getByText(/Check now works up to 4 times a day/)).toBeVisible();
  await doc.capture('held', 'Check now greyed out, with the limit and the time it can run next.', {
    fullPage: true,
  });
});

test('@doc bank balance', async ({ page, doc }) => {
  doc.guide('sync-your-bank-and-check-balances');
  await stage(page, {});
  await page.goto('/accounts');
  const line = page.getByRole('button', {
    name: /^Your bank says \$2,510\.15, which is \$30\.00 more\./,
  });
  await expect(line).toBeVisible();
  await doc.capture(
    'difference',
    "Accounts, with one line giving the bank's balance and how much more it is.",
    {
      highlight: line,
      step: 2,
    },
  );
  await line.click();
  await expect(page.getByText("That's the whole difference.")).toBeVisible();
  await doc.capture(
    'gap',
    "The line opened: two entries not at the bank yet, the whole difference, and Use the bank's balance.",
    {
      highlight: page.locator('app-bank-balance-note .gap'),
    },
  );
  // Inside the opened list, under what explains the difference (0.8.0).
  const use = page.getByRole('button', { name: /^Use the bank's balance/ });
  await use.click();
  await expect(page.getByRole('dialog')).toContainText('Nightjar Budget has');
  await doc.capture(
    'correct',
    "The Correct the balance window, filled in with the bank's balance and date.",
    {
      highlight: page
        .getByRole('dialog')
        .getByRole('button', { name: 'Correct balance', exact: true }),
      step: 4,
    },
  );
  await page
    .getByRole('dialog')
    .getByRole('button', { name: 'Correct balance', exact: true })
    .click();
  await expect(page.getByText('Balance corrected.')).toBeVisible();
  await page.getByRole('link', { name: 'Transactions' }).first().click();
  // A row from the bank wears a small link badge on its picture.
  const tag = ledger(page).locator('app-avatar .badge-bank').first();
  await expect(tag).toBeVisible();
  await doc.capture(
    'ledger',
    'Transactions, with a link badge on the picture of each row that came from the bank.',
    {
      highlight: tag,
    },
  );
});

// #184: one status line per linked account, pending at the bank, and New rows. Made-up bank data
// from `bankStatus184` in helpers/mock-bank.ts.
test('@doc bank status', async ({ page, doc }) => {
  doc.guide('sync-your-bank-and-check-balances');
  await stage(page, { bankStatus184: true });
  await page.goto('/accounts');
  const fresh = page.getByRole('link', { name: '2 new transactions from your bank' });
  await expect(fresh).toBeVisible();
  await expect(
    page.getByText("Harbor Credit Union hasn't sent anything new since Aug 18, 2026."),
  ).toBeVisible();
  await doc.capture('status', 'Accounts, with one line from the bank under each linked account.', {
    fullPage: true,
  });
  await doc.capture(
    'pending',
    'Everyday Checking with 2 new transactions from your bank and its charges pending at the bank.',
    { focus: page.locator('li', { has: fresh }).first() },
  );

  await page.getByRole('button', { name: /bank says \$2,485\.40/ }).click();
  await expect(page.getByText('Together, these are the whole difference.')).toBeVisible();
  await doc.capture(
    'gap-pending',
    'The difference opened: entries not at the bank yet, and pending charges that explain the rest.',
    { focus: page.locator('app-bank-balance-note').first() },
  );

  await page.getByRole('button', { name: /^Use the bank's balance/ }).click();
  await expect(page.getByText('3 charges are still pending at the bank.')).toBeVisible();
  await doc.capture(
    'pending-warning',
    "The warning before Use the bank's balance: 3 charges are still pending, and Correct anyway.",
    { focus: page.locator('app-bank-balance-note').first() },
  );
  // Correct anyway goes on to the same Correct balance window as before.
  await page.getByRole('button', { name: 'Correct anyway' }).click();
  await expect(page.getByRole('dialog')).toContainText('Nightjar Budget has');
});

test('@doc bank status card', async ({ page, doc }) => {
  doc.guide('sync-your-bank-and-check-balances');
  await stage(page, { bankStatus184: true });
  await page.goto('/accounts/acc-0003/card');
  const change = page.getByRole('link', { name: 'Change Sync from' });
  await expect(change).toBeVisible();
  await doc.capture(
    'left-out',
    'Travel Card saying 4 bank rows were left out, with Change Sync from, and charges pending at the bank.',
    { focus: page.locator('section', { has: change }).first() },
  );
});

test('@doc bank status new', async ({ page, doc }) => {
  doc.guide('sync-your-bank-and-check-balances');
  await stage(page, { bankStatus184: true });
  await page.goto('/accounts');
  await page.getByRole('link', { name: '2 new transactions from your bank' }).click();
  const chip = page.getByTestId('new-from-bank-filter');
  await expect(chip).toBeVisible();
  await doc.capture(
    'new',
    'Transactions filtered to New from your bank, with the two new rows marked New.',
    { highlight: chip, fullPage: true },
  );
});

test('@doc bank questions', async ({ page, doc }) => {
  doc.guide('answer-bank-questions');
  await stage(page, { questions: true });
  await page.goto('/bank-connections');
  const link = page.getByRole('link', { name: '2 bank transactions need an answer' }).first();
  await expect(link).toBeVisible();
  await doc.capture('link', 'A connection saying 2 bank transactions need an answer.', {
    highlight: link,
    step: 2,
  });
  await link.click();
  await expect(page.getByRole('button', { name: 'Same one' })).toBeVisible();
  await doc.capture(
    'list',
    'Needs you, with each bank row beside the entry already there, and the answers.',
    {
      fullPage: true,
    },
  );
  await page.getByRole('button', { name: 'Same one' }).click();
  await expect(page.getByText('Matched to your entry.')).toBeVisible();
  await doc.capture('answered', 'Matched to your entry., with one question left.');
});

test('@doc bank changed amount', async ({ page, doc }) => {
  doc.guide('answer-bank-questions');
  await stage(page, { questions: true, changedAmount: true });
  await page.goto('/bank-connections/questions');
  const change = page.getByText("Your $36.00 → bank's $42.00");
  await expect(change).toBeVisible();
  await doc.capture(
    'changed',
    "A question whose bank amount differs, saying Your $36.00 → bank's $42.00.",
    {
      highlight: change,
    },
  );
});

test('@doc bank questions after', async ({ page, doc }) => {
  doc.guide('answer-bank-questions');
  await stage(page, { questions: true, afterwards: true });
  await page.goto('/bank-connections/questions');
  await expect(page.getByText('You recorded this after the bank brought it in.')).toHaveCount(2);
  const keep = page.getByRole('button', { name: "Keep yours, with the bank's details" });
  await doc.capture(
    'after-list',
    'Two questions about rows you recorded after the bank brought them in, with their answers.',
    {
      fullPage: true,
    },
  );
  await keep.click();
  await expect(page.getByText("Kept yours and removed the bank's copy.")).toBeVisible();
  await doc.capture('after-answered', "Kept yours and removed the bank's copy., with one left.");
});

test('@doc bank questions after gone', async ({ page, doc }) => {
  doc.guide('answer-bank-questions');
  await stage(page, { questions: true, afterwards: true, afterwardsGone: true });
  await page.goto('/bank-connections/questions');
  const keepBoth = page.getByRole('button', { name: 'Keep both' }).nth(1);
  await expect(keepBoth).toBeVisible();
  await doc.capture(
    'after-gone',
    'A question whose recorded row has changed, with only Keep both.',
    {
      focus: page.locator('li.question').nth(1),
    },
  );
});

test('@doc bank check-in', async ({ page, doc }) => {
  doc.guide('answer-bank-questions');
  await stage(page, { questions: true });
  await page.goto('/check-in');
  const same = page.getByRole('button', { name: 'Same one' });
  await expect(same).toBeVisible();
  await same.scrollIntoViewIfNeeded();
  await doc.capture(
    'checkin',
    'The weekly check-in, step 1, with the bank questions under Needs you.',
  );
});

test('@doc bank paused', async ({ page, doc }) => {
  doc.guide('pause-reconnect-or-disconnect-your-bank');
  await stage(page, { connection: 'restored' });
  await page.goto('/bank-connections');
  const resume = page.getByRole('button', { name: 'Resume' });
  await expect(resume).toBeVisible();
  await doc.capture('restored', 'A connection Paused after a restore, with Resume.', {
    highlight: resume,
    step: 2,
    fullPage: true,
  });
  await resume.click();
  await expect(page.getByRole('dialog')).toContainText('can come back');
  await doc.capture('resume', 'The Resume syncing? window.');
});

test('@doc bank owner gone', async ({ page, doc }) => {
  doc.guide('pause-reconnect-or-disconnect-your-bank');
  await stage(page, { connection: 'ownerGone' });
  await page.goto('/bank-connections');
  await expect(page.getByText('Paused', { exact: true })).toBeVisible();
  await doc.capture('owner-gone', 'A connection Paused because its owner is no longer an owner.', {
    fullPage: true,
  });
});

test('@doc bank reconnect and disconnect', async ({ page, doc }) => {
  doc.guide('pause-reconnect-or-disconnect-your-bank');
  await stage(page, { connection: 'someoneElses' });
  await page.goto('/bank-connections');
  await page.getByRole('button', { name: 'Reconnect' }).click();
  await expect(page.getByRole('dialog')).toContainText('replaces their SimpleFIN');
  await doc.capture('takeover', 'The Replace their connection? window.');
  await page.getByRole('dialog').getByRole('button', { name: 'Reconnect' }).click();
  const field = page.getByLabel('SimpleFIN setup token');
  await field.fill('aW52ZW50ZWQ=');
  await page.getByRole('button', { name: 'Cancel' }).scrollIntoViewIfNeeded();
  await doc.capture(
    'reconnect',
    'The setup token field open under the connection, with Reconnect and Cancel.',
  );
  await page.getByRole('button', { name: 'Cancel' }).click();
  await page.getByRole('button', { name: 'Disconnect' }).click();
  await expect(page.getByRole('dialog')).toContainText('disable the token');
  await doc.capture('disconnect', 'The Disconnect this bank? window.');
});

test('@doc bank viewer', async ({ page, doc }) => {
  doc.guide('sync-your-bank-and-check-balances');
  await stage(page, { questions: true }, 'viewer');
  await page.goto('/bank-connections');
  await expect(page.getByText('Harbor Credit Union').first()).toBeVisible();
  await doc.capture('viewer', 'Banks as a Viewer sees it, with no buttons.', {
    fullPage: true,
  });
});

test('@doc bank viewer questions', async ({ page, doc }) => {
  doc.guide('answer-bank-questions');
  await stage(page, { questions: true }, 'viewer');
  await page.goto('/bank-connections/questions');
  await expect(page.getByText('An owner or member answers these.')).toBeVisible();
  await doc.capture('viewer', 'Needs you as a Viewer sees it, with no answer buttons.');
});

test('@doc bank off for a member', async ({ page, doc }) => {
  doc.guide('connect-your-bank');
  await stage(page, { enabled: false, connection: 'none' }, 'member');
  await page.goto('/bank-connections');
  await expect(page.getByText('until whoever runs your server turns them on')).toBeVisible();
  await doc.capture(
    'off-member',
    'Bank connections saying they are off until whoever runs your server turns them on.',
  );
});

const dialog = (page: Page) => page.getByRole('dialog');
const offer = (page: Page) => dialog(page).locator('app-bank-row-offer');

/** The offer has arrived, its closest row is picked, and it is on screen. */
async function offered(page: Page) {
  await expect(offer(page).getByRole('radio').first()).toBeChecked();
  await offer(page).locator('fieldset').last().scrollIntoViewIfNeeded();
}

test('@doc bank row mark paid', async ({ page, doc }) => {
  doc.guide('use-the-banks-row');
  await stage(page, {});
  await page.goto('/bills');
  await page
    .getByRole('region', { name: 'Your bills' })
    .getByRole('listitem')
    .filter({ hasText: 'Cleaner' })
    .first()
    .getByRole('button', { name: /Mark paid/ })
    .first()
    .click();
  await dialog(page).getByLabel('Paid from').selectOption({ label: 'Everyday Checking' });
  await offered(page);
  await doc.capture('bill', "Marking a bill paid, with the bank's row chosen.", {
    highlight: offer(page).locator('fieldset'),
  });
});

test('@doc bank row paycheck', async ({ page, doc }) => {
  doc.guide('use-the-banks-row');
  await stage(page, {});
  await page.goto('/bills');
  // Salary's paycheck under Coming in (Redesign A), with Mark received on its row.
  await page
    .getByRole('region', { name: 'Coming in', exact: true })
    .getByRole('listitem')
    .filter({ has: page.getByText('Salary', { exact: true }) })
    .getByRole('button', { name: /^Mark received/ })
    .first()
    .click();
  await offered(page);
  await doc.capture(
    'paycheck',
    'Marking a paycheck received, with the deposit from the bank chosen.',
  );
});

test('@doc bank row debt', async ({ page, doc }) => {
  doc.guide('use-the-banks-row');
  await stage(page, {});
  await page.goto('/debt-plan/deb-0001');
  await page.getByRole('button', { name: 'Log a payment' }).first().click();
  await dialog(page).getByLabel('Paid from').selectOption({ label: 'Everyday Checking' });
  await offered(page);
  await doc.capture('debt', 'Logging a debt payment, with the bank row chosen.');
});

test('@doc bank row goal', async ({ page, doc }) => {
  doc.guide('use-the-banks-row');
  await stage(page, {});
  await page.goto('/goals/gol-0002');
  await page.getByRole('button', { name: 'Set money aside' }).click();
  await dialog(page).getByLabel('Amount').fill('50');
  await dialog(page).getByLabel('From').selectOption({ label: 'Everyday Checking' });
  await expect(offer(page).locator('fieldset')).toHaveCount(2);
  await offered(page);
  await doc.capture('goal', 'Setting money aside, with one bank row offered for each account.');
});

test('@doc bank row card', async ({ page, doc }) => {
  doc.guide('use-the-banks-row');
  await stage(page, {});
  await page.goto('/transactions');
  await page.getByRole('button', { name: 'Pay a card' }).click();
  await dialog(page).getByLabel('Paid from').selectOption({ label: 'Everyday Checking' });
  await offered(page);
  await doc.capture('card', 'Paying a card, with the bank row for the account the money left.');
});

test('@doc bank row undo', async ({ page, doc }) => {
  doc.guide('use-the-banks-row');
  await stage(page, {});
  await openLedger(page);
  const panel = await openRow(page, /^Moved to /);
  await panel.getByRole('button', { name: 'Delete', exact: true }).click();
  await expect(formDialog(page)).toContainText('Rows that came from the bank stay');
  await doc.capture('undo', 'Deleting a transfer: the window says rows from the bank stay.');
});
