import { expect, test } from '../../helpers/doc-capture.js';
import { mockApi, type MockSession } from '../../helpers/mock-api.js';
import { mockBank, type BankOptions } from '../../helpers/mock-bank.js';
import type { Page } from '@playwright/test';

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
    'Bank connections with the Before you connect notice and Banks in the menu.',
    {
      highlight: page.getByRole('link', { name: 'Banks', exact: true }),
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
  await stage(page, { configured: false, connection: 'none' });
  await page.goto('/bank-connections');
  await expect(page.getByRole('heading', { name: 'Bank connections are off' })).toBeVisible();
  await doc.capture(
    'off',
    'Bank connections are off, with what the person who runs the server does.',
  );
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

  await cards.nth(0).getByLabel('Link to an existing account').check();
  await doc.capture(
    'existing',
    'Checking set to Link to an existing account, with Account and Sync from.',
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

  await cards.nth(1).getByLabel('Create a new account').check();
  await cards.nth(1).getByLabel('Type').selectOption('SAVINGS');
  await doc.capture(
    'create',
    'Holiday Savings set to Create a new account, with Name, Type, Last four and Opening balance.',
    {
      focus: cards.nth(1),
    },
  );
  await cards.nth(2).scrollIntoViewIfNeeded();
  await doc.capture(
    'nocurrency',
    'A bank account in a currency Budget Owl does not hold, and Save links.',
    {
      highlight: page.getByRole('button', { name: 'Save links' }),
      step: 8,
    },
  );
});

test('@doc bank relink', async ({ page, doc }) => {
  doc.guide('link-your-bank-accounts');
  await stage(page, { linkedList: true, leftBehind: true });
  await page.goto('/bank-connections/bcn-1/accounts');
  const card = page.locator('app-bank-link-card').nth(0);
  await card.getByLabel("Don't sync").check();
  await doc.capture(
    'unlink',
    "A linked account set to Don't sync, saying synced transactions stay.",
    {
      focus: card,
    },
  );
  await card.getByLabel('Link to an existing account').check();
  await card.getByLabel('Account', { exact: true }).selectOption({ label: 'Joint Checking' });
  const move = card.getByLabel("Move this link's synced rows");
  await move.check();
  await doc.capture(
    'move',
    "A link changed to another account, with Move this link's synced rows ticked.",
    {
      focus: card,
    },
  );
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
  const sync = page.getByRole('button', { name: 'Sync now' });
  await expect(sync).toBeVisible();
  await doc.capture(
    'card',
    'A connection showing Connected, when it last synced, the linked accounts and Sync now.',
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
  await expect(page.getByText('Some problems')).toBeVisible();
  await doc.capture(
    'problems',
    'A connection showing Some problems, a message from SimpleFIN and a row that could not be read.',
    {
      fullPage: true,
    },
  );
});

test('@doc bank limited', async ({ page, doc }) => {
  doc.guide('sync-your-bank-and-check-balances');
  await stage(page, { limited: true });
  await page.goto('/bank-connections');
  await expect(page.getByText(/Sync now can run again /)).toBeVisible();
  await doc.capture('held', 'Sync now greyed out, with the time it can run again.', {
    fullPage: true,
  });
});

test('@doc bank balance', async ({ page, doc }) => {
  doc.guide('sync-your-bank-and-check-balances');
  await stage(page, {});
  await page.goto('/accounts');
  await expect(page.getByText('Difference $30.00')).toBeVisible();
  const use = page.getByRole('button', { name: /^Use the bank's balance/ });
  await doc.capture(
    'difference',
    'Accounts, showing the bank balance, the Budget Owl balance and the difference.',
    {
      highlight: use,
      step: 2,
    },
  );
  await use.click();
  await expect(page.getByRole('dialog')).toContainText('Budget Owl has');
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
  const tag = page.locator('.ledger').getByText('Synced').first();
  await expect(tag).toBeVisible();
  await doc.capture(
    'ledger',
    'Transactions, with Synced beside the rows that came from the bank.',
    {
      highlight: tag,
    },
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
    'Same one?, with each bank row beside the entry already there, and the answers.',
    {
      fullPage: true,
    },
  );
  await page.getByRole('button', { name: 'Same one' }).click();
  await expect(page.getByText('Matched to your entry.')).toBeVisible();
  await doc.capture('answered', 'Matched to your entry., with one question left.');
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
  await doc.capture('viewer', 'Bank connections as a Viewer sees it, with no buttons.', {
    fullPage: true,
  });
});

test('@doc bank viewer questions', async ({ page, doc }) => {
  doc.guide('answer-bank-questions');
  await stage(page, { questions: true }, 'viewer');
  await page.goto('/bank-connections/questions');
  await expect(page.getByText('An owner or member answers these.')).toBeVisible();
  await doc.capture('viewer', 'Same one? as a Viewer sees it, with no answer buttons.');
});
