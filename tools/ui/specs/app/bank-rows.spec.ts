import type { Page } from '@playwright/test';
import { mockApi, type MockOptions } from '../../helpers/mock-api.js';
import { mockBank, type BankOptions } from '../../helpers/mock-bank.js';
import { expect, test } from '../../helpers/ui-test.js';

/**
 * **Use the bank's row** (`docs/features/bank-connections.md`, rule 30): every sheet that records
 * money offers the synced row first. Choosing it sends the server's token and records nothing.
 *
 * Runs on the frozen demo day, 20 August 2026, at both viewports, light and dark.
 */

async function start(page: Page, options: MockOptions = {}, bankOptions: BankOptions = {}) {
  await page.clock.setFixedTime(new Date('2026-08-20T12:00:00Z'));
  const calls = await mockApi(page, { session: 'owner', ...options });
  const bank = await mockBank(page, bankOptions);
  return { calls, bank };
}

type Ui = Parameters<Parameters<typeof test>[2]>[0]['ui'];

const sheet = (page: Page) => page.getByRole('dialog');
const offer = (page: Page) => sheet(page).locator('app-bank-row-offer');

async function check(page: Page, ui: Ui, label: string) {
  await expect(offer(page).getByRole('radio').first()).toBeChecked();
  await offer(page).locator('fieldset').last().scrollIntoViewIfNeeded();
  await ui.shot(label);
  expect(await ui.a11y(label)).toBe(0);
  await ui.noOverflow();
}

/** The body of the one write to a path, once it has gone. */
async function written(
  calls: Array<{ method: string; path: string; body?: unknown }>,
  path: RegExp,
): Promise<Record<string, unknown>> {
  const find = () =>
    calls.find((call) => ['POST', 'PUT'].includes(call.method) && path.test(call.path));
  await expect.poll(() => find() !== undefined).toBe(true);
  return find()!.body as Record<string, unknown>;
}

const billNamed = (page: Page, name: string) =>
  page
    .getByRole('region', { name: 'Your bills' })
    .getByRole('listitem')
    .filter({ hasText: name })
    .first();

/**
 * Salary's paycheck still to come in, under Coming in (Redesign A): rows are ordered by date
 * across every source now, so the source is named rather than taken as the first. Mark received is
 * the paycheck row's one control in the open; everything else is under its More.
 */
const firstPaycheck = (page: Page) =>
  page
    .getByRole('region', { name: 'Coming in', exact: true })
    .getByRole('listitem')
    .filter({ has: page.getByText('Salary', { exact: true }) })
    .filter({ has: page.getByRole('button', { name: /^Mark received/ }) })
    .first();

async function markPaid(page: Page, ui: Ui, tag: string) {
  const { calls } = await start(page);
  await page.goto('/bills');
  await billNamed(page, 'Cleaner')
    .getByRole('button', { name: /Mark paid/ })
    .first()
    .click();
  await sheet(page).getByLabel('Paid from').selectOption({ label: 'Everyday Checking' });
  await expect(offer(page)).toContainText('from the bank on');
  await check(page, ui, `bank-row-mark-paid-${tag}`);
  await sheet(page).getByRole('button', { name: 'Save' }).click();
  expect(await written(calls, /\/occurrences\//)).toMatchObject({
    status: 'PAID',
    paidFromAccountId: 'acc-0001',
    actualAmount: expect.any(String),
    bankMatchToken: 'match-0',
  });
  ui.noErrors();
}

async function paycheck(page: Page, ui: Ui, tag: string) {
  const { calls } = await start(page);
  await page.goto('/bills');
  await firstPaycheck(page).getByRole('button', { name: /^Mark received/ }).click();
  await expect(offer(page)).toContainText('DEPOSIT 8841');
  await check(page, ui, `bank-row-paycheck-${tag}`);
  await sheet(page).getByRole('button', { name: 'Mark received' }).click();
  expect(await written(calls, /\/paychecks\//)).toEqual({
    receivedAmount: '3200',
    bankMatchToken: 'match-0',
    requireDeposit: true,
  });
  ui.noErrors();
}

async function debtPayment(page: Page, ui: Ui, tag: string) {
  const { calls } = await start(page);
  await page.goto('/debt-plan/deb-0001');
  await page.getByRole('button', { name: 'Log a payment' }).first().click();
  await sheet(page).getByLabel('Paid from').selectOption({ label: 'Everyday Checking' });
  await expect(offer(page)).toContainText('from the bank on');
  await check(page, ui, `bank-row-debt-${tag}`);
  await sheet(page).getByRole('button', { name: 'Record it' }).click();
  const body = await written(calls, /\/debts\/deb-0001\/payments$/);
  expect(body).toMatchObject({ bankMatchToken: 'match-0', paidFromAccountId: 'acc-0001' });
  expect(body['recordTransaction']).toBeUndefined();
  ui.noErrors();
}

async function goal(page: Page, ui: Ui, tag: string) {
  const { calls } = await start(page);
  await page.goto('/goals/gol-0002');
  await page.getByRole('button', { name: 'Set money aside' }).click();
  await sheet(page).getByLabel('Amount').fill('50');
  await sheet(page).getByLabel('From').selectOption({ label: 'Everyday Checking' });
  // Two legs: out of one linked account and into the other.
  await expect(offer(page).locator('fieldset')).toHaveCount(2);
  await check(page, ui, `bank-row-goal-${tag}`);
  await sheet(page).getByRole('button', { name: 'Set aside' }).click();
  expect((await written(calls, /\/contributions$/))['bankMatchTokens']).toEqual([
    'match-0',
    'match-1',
  ]);
  ui.noErrors();
}

async function payFrom(page: Page, ui: Ui, tag: string) {
  const { calls } = await start(page);
  await page.goto('/accounts/acc-0003/card');
  await page.getByRole('button', { name: 'Pay from…' }).click();
  await sheet(page).getByLabel('Pay from').selectOption({ label: 'Everyday Checking' });
  await sheet(page).getByLabel('Amount').fill('80');
  await expect(offer(page)).toContainText('from the bank on');
  await check(page, ui, `bank-row-pay-from-${tag}`);
  await sheet(page).locator('button[type="submit"]').click();
  expect((await written(calls, /\/card-payments$/))['bankMatchTokens']).toEqual(['match-0']);
  ui.noErrors();
}

async function payCards(page: Page, ui: Ui, tag: string) {
  const { calls } = await start(page);
  await page.goto('/transactions');
  await page.getByRole('button', { name: 'Pay a card' }).click();
  await sheet(page).getByLabel('Paid from').selectOption({ label: 'Everyday Checking' });
  await expect(offer(page)).toContainText('from the bank on');
  await check(page, ui, `bank-row-pay-a-card-${tag}`);
  await sheet(page).locator('button[type="submit"]').click();
  expect((await written(calls, /^\/api\/card-payments$/))['bankMatchTokens']).toEqual(['match-0']);
  ui.noErrors();
}

for (const theme of ['light', 'dark'] as const) {
  test.describe(`bank rows, ${theme}`, () => {
    test.beforeEach(async ({ page }) => {
      await page.addInitScript((mode) => localStorage.setItem('budget-owl.theme', mode), theme);
    });
    test('mark paid', async ({ page, ui }) => {
      await markPaid(page, ui, theme);
    });
    test('paycheck received', async ({ page, ui }) => {
      await paycheck(page, ui, theme);
    });
    test('debt payment', async ({ page, ui }) => {
      await debtPayment(page, ui, theme);
    });
    test('goal set-aside', async ({ page, ui }) => {
      await goal(page, ui, theme);
    });
    test('pay from, on the card page', async ({ page, ui }) => {
      await payFrom(page, ui, theme);
    });
    test('pay a card', async ({ page, ui }) => {
      await payCards(page, ui, theme);
    });
  });
}

test.describe('bank rows, the other ways', () => {
  test('rows synced before an unlink are still offered', async ({ page, ui }) => {
    await start(page, {}, { unlinked: true });
    await page.goto('/debt-plan/deb-0001');
    await page.getByRole('button', { name: 'Log a payment' }).first().click();
    await sheet(page).getByLabel('Paid from').selectOption({ label: 'Everyday Checking' });
    await expect(offer(page)).toContainText('from the bank on');
    await check(page, ui, 'bank-row-after-unlink');
    ui.noErrors();
  });

  test('a household with no connection is offered nothing and held for nothing', async ({
    page,
    ui,
  }) => {
    const { bank } = await start(page, {}, { connection: 'none' });
    await page.goto('/debt-plan/deb-0001');
    await page.getByRole('button', { name: 'Log a payment' }).first().click();
    await sheet(page).getByLabel('Paid from').selectOption({ label: 'Everyday Checking' });
    await expect(sheet(page).getByRole('button', { name: 'Record it' })).toBeEnabled();
    await expect.poll(() => bank.some((call) => call.path === '/api/bank-connections')).toBe(true);
    await expect(offer(page).getByRole('radio')).toHaveCount(0);
    expect(bank.filter((call) => call.path === '/api/bank-candidates')).toEqual([]);
    ui.noErrors();
  });

  for (const unlinked of [false, true]) {
    const which = unlinked ? 'after an unlink' : 'on a linked account';
    test(`one tap asks first when the bank has the payment, ${which}`, async ({ page, ui }) => {
      const { calls } = await start(
        page,
        {
          adjustBills: (bills) => {
            for (const bill of bills) {
              if (bill['name'] === 'Cleaner') {
                bill['paidFromAccountId'] = 'acc-0001';
                bill['paidFromAccountName'] = 'Everyday Checking';
              }
            }
          },
        },
        { unlinked },
      );
      await page.goto('/bills');
      await billNamed(page, 'Cleaner')
        .getByRole('button', { name: /Mark paid/ })
        .first()
        .click();
      await expect(sheet(page)).toContainText('Mark Cleaner paid');
      await expect(offer(page)).toContainText('from the bank on');
      expect(calls.filter((call) => call.method === 'PUT')).toEqual([]);
      // Recording a new one is still a choice.
      await sheet(page).getByLabel('Record a new one').check();
      await sheet(page).getByRole('button', { name: 'Save' }).click();
      const body = await written(calls, /\/occurrences\//);
      expect(body['bankMatchToken']).toBeUndefined();
      expect(body['bankRowsDeclined']).toBe(true);
      ui.noErrors();
    });
  }

  test('a stale offer is said in words and asked again', async ({ page, ui }) => {
    const { bank } = await start(page);
    await page.route('**/api/income/*/paychecks/*', (route) =>
      route.fulfill({
        status: 409,
        contentType: 'application/problem+json',
        body: JSON.stringify({ status: 409, code: 'bank-match-stale' }),
      }),
    );
    await page.goto('/bills');
    await firstPaycheck(page).getByRole('button', { name: /^Mark received/ }).click();
    await expect(offer(page)).toContainText('DEPOSIT 8841');
    await sheet(page).getByRole('button', { name: 'Mark received' }).click();
    await expect(sheet(page).getByRole('alert')).toContainText('The bank rows changed.');
    await expect
      .poll(() => bank.filter((call) => call.path === '/api/bank-candidates').length)
      .toBe(2);
    await check(page, ui, 'bank-row-stale');
  });
});
