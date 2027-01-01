import type { Page } from '@playwright/test';
import { mockApi, type MockSession } from '../../helpers/mock-api.js';
import { mockBank } from '../../helpers/mock-bank.js';
import { expect, test } from '../../helpers/ui-test.js';

/**
 * *Needs you* (`docs/features/bank-connections.md`, *Redesign (A)*): every question in one list,
 * each answer calling the endpoint it always called. *Kept by hand* records the payment, so the
 * account's balance moves (CLAUDE.md #13), and Undo moves it back (ADR-0045).
 *
 * The demo Cleaner is pointed at the Travel Card, which no bank can see, so its visit on 21 August
 * is due within the seven days *Kept by hand* looks ahead.
 */
async function start(page: Page, session: MockSession = 'owner', dark = false) {
  if (dark) {
    await page.addInitScript(() => localStorage.setItem('budget-owl.theme', 'dark'));
  }
  await page.clock.setFixedTime(new Date('2026-08-20T12:00:00Z'));
  return mockApi(page, {
    session,
    today: '2026-08-20',
    adjustBills: (bills) => {
      const cleaner = bills.find((bill) => bill.id === 'bil-0002');
      if (cleaner) {
        Object.assign(cleaner, {
          paidFromAccountId: 'acc-0003',
          paidFromAccountName: 'Travel Card',
        });
      }
    },
  });
}

type Ui = Parameters<Parameters<typeof test>[2]>[0]['ui'];

async function check(ui: Ui, label: string) {
  await ui.shot(label);
  expect(await ui.a11y(label)).toBe(0);
  await ui.noOverflow();
  ui.noErrors();
}

const keptTitle = "Record this month's $40.00 payment?";
const accounts = (page: Page) => page.getByRole('region', { name: 'Accounts', exact: true });

for (const dark of [false, true]) {
  const theme = dark ? '-dark' : '';

  test(`kept by hand: Mark paid records the payment and moves the account${theme}`, async ({
    page,
    ui,
  }) => {
    const calls = await start(page, 'owner', dark);
    await page.goto('/needs-you');
    const item = page.getByRole('listitem').filter({ hasText: keptTitle });
    await expect(item.getByText('Kept by hand · Cleaner')).toBeVisible();
    // The note says what the tap moves before it is pressed, and is tied to the button.
    await expect(item.getByText("'Mark paid' takes $40.00 from Travel Card.")).toBeVisible();
    await check(ui, `needs-you-kept${theme}`);

    await item.getByRole('button', { name: 'Mark paid' }).click();
    await expect(page.getByText('Cleaner marked paid.')).toBeVisible();
    const wrote = calls.filter((one) => one.method !== 'GET' && one.path.startsWith('/api/bills'));
    expect(wrote.map((one) => `${one.method} ${one.path}`)).toEqual([
      'PUT /api/bills/bil-0002/occurrences/2026-08-21',
    ]);
    expect(wrote[0].body).toMatchObject({ status: 'PAID', paidFromAccountId: 'acc-0003' });
    expect(wrote[0].headers?.['idempotency-key']).toBeTruthy();
    await expect(page.getByText(keptTitle)).toHaveCount(0);

    // The Travel Card carries the payment: -$318.44 before, -$358.44 after.
    await page.goto('/');
    await expect(
      accounts(page).getByRole('listitem').filter({ hasText: 'Travel Card' }),
    ).toContainText('-$358.44');
  });
}

test('kept by hand: Undo removes only what Mark paid recorded, and the balance comes back', async ({
  page,
}) => {
  const calls = await start(page);
  await page.goto('/');
  const card = page.getByRole('region', { name: 'Needs you', exact: true });
  const travel = accounts(page).getByRole('listitem').filter({ hasText: 'Travel Card' });
  await expect(travel).toContainText('-$318.44');

  // Answered on Home, in place (ADR-0085): the same endpoint as the page.
  await card
    .getByRole('listitem')
    .filter({ hasText: keptTitle })
    .getByRole('button', { name: 'Mark paid' })
    .click();
  await expect(card.getByText('Cleaner marked paid.')).toBeVisible();
  await expect(travel).toContainText('-$358.44');

  await card.getByRole('button', { name: 'Undo' }).click();
  await expect(card.getByText('Undone.')).toBeVisible();
  expect(calls.filter((one) => one.method === 'DELETE').map((one) => one.path)).toEqual([
    '/api/bills/bil-0002/occurrences/2026-08-21',
  ]);
  await expect(travel).toContainText('-$318.44');
  await expect(card.getByText(keptTitle)).toBeVisible();
});

test('kept by hand: Not yet writes nothing and waits until tomorrow', async ({ page }) => {
  const calls = await start(page);
  await page.goto('/needs-you');
  const item = page.getByRole('listitem').filter({ hasText: keptTitle });
  await item.getByRole('button', { name: 'Not yet' }).click();
  await expect(page.getByText(keptTitle)).toHaveCount(0);
  await page.reload();
  await expect(page.getByRole('heading', { name: 'Needs you', level: 1 })).toBeVisible();
  await expect(page.getByText(keptTitle)).toHaveCount(0);
  expect(calls.filter((one) => one.method !== 'GET')).toEqual([]);
});

test('Skip for good asks once more, and only then skips', async ({ page, ui }) => {
  await page.clock.setFixedTime(new Date('2026-08-20T12:00:00Z'));
  await mockApi(page, { session: 'owner' });
  const calls = await mockBank(page, { questions: true, connection: 'linked' });
  await page.goto('/needs-you');
  const question = page.getByRole('listitem').filter({ hasText: 'CORNER BAKERY 0441' });
  await question.getByRole('button', { name: 'Skip for good' }).click();
  expect(calls.filter((one) => one.method === 'POST')).toEqual([]);
  const ask = question.getByRole('group', { name: 'Skip this for good?' });
  await expect(ask).toBeVisible();
  await check(ui, 'needs-you-skip-ask');

  await ask.getByRole('button', { name: 'Cancel' }).click();
  await expect(ask).toHaveCount(0);
  await question.getByRole('button', { name: 'Skip for good' }).click();
  await question.getByRole('button', { name: 'Yes, skip it' }).click();
  await expect(page.getByText('CORNER BAKERY 0441')).toHaveCount(0);
  expect(calls.filter((one) => one.method === 'POST')).toEqual([
    {
      method: 'POST',
      path: '/api/bank-matches/bmq-1/answer',
      body: expect.objectContaining({ answer: 'SKIP' }),
    },
  ]);
});

test('an answer that lost a race reads the questions again instead of guessing', async ({
  page,
}) => {
  await page.clock.setFixedTime(new Date('2026-08-20T12:00:00Z'));
  await mockApi(page, { session: 'owner' });
  const calls = await mockBank(page, { questions: true, connection: 'linked' });
  // Answered on another device first: the server refuses the stale match.
  await page.route('**/api/bank-matches/bmq-1/answer', (route) =>
    route.fulfill({
      status: 409,
      contentType: 'application/problem+json',
      json: { title: 'Changed', status: 409, code: 'bank-match-stale' },
    }),
  );
  await page.goto('/needs-you');
  const question = page.getByRole('listitem').filter({ hasText: 'CORNER BAKERY 0441' });
  const reads = () =>
    calls.filter((one) => one.method === 'GET' && one.path === '/api/bank-matches').length;
  const before = reads();
  await question.getByRole('button', { name: 'Same one' }).click();
  await expect.poll(reads).toBeGreaterThan(before);
  await expect(page.getByRole('heading', { name: 'Needs you', level: 1 })).toBeVisible();
});

test('a viewer reads every question and presses nothing', async ({ page, ui }) => {
  const calls = await start(page, 'viewer');
  await page.goto('/needs-you');
  await expect(page.getByText(keptTitle)).toBeVisible();
  await expect(page.getByRole('button', { name: 'Mark paid' })).toHaveCount(0);
  await expect(page.getByRole('button', { name: 'Not yet' })).toHaveCount(0);
  await check(ui, 'needs-you-viewer');
  expect(calls.filter((one) => one.method !== 'GET')).toEqual([]);
});
