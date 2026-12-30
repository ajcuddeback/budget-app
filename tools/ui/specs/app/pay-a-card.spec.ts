import type { Page } from '@playwright/test';
import { mockApi } from '../../helpers/mock-api.js';
import { expect, test } from '../../helpers/ui-test.js';

/**
 * Redesign A: Paid shows the latest three until Show all, and "Paid from …" sits under the row's
 * More. Opens both, so a paid row and its account link are on screen.
 */
async function openPaid(page: import('@playwright/test').Page): Promise<void> {
  await expect(page.getByRole('heading', { name: 'Paid', exact: true })).toBeVisible();
  const showAll = page.getByRole('button', { name: /^Show all/ });
  if (await showAll.count()) await showAll.click();
}

/**
 * Pay a card: `docs/features/money-flow.md`, "Pay a card" (#66, ADR-0058), the web half.
 *
 * What these hold in place, so a later redesign cannot quietly drop it:
 *
 * - **Transactions offers Pay a card to an owner or member, beside Move money**, and a viewer
 *   sees every figure and none of the buttons.
 * - **The sheet opens on the card that owes most**, offers the Minimum only for a card whose page
 *   reports one, and sends every amount as a string.
 * - **A lump sum** is up to five cards, one source and one date, with the total shown; the toast
 *   says what each card's payment did besides (the plan, the bill, why the plan was not updated).
 * - **The card page** adds paid this and last month, the minimum, the next due date and a marker
 *   on a payment that was part of a lump sum.
 * - **A debt payment a card payment logged** says so and points at the card to undo it.
 * - **A bill a card payment paid** says so, as an automatic match.
 * - **The check-in asks "Did you pay …?"**, and Not yet stores nothing.
 * - **A server a release behind** shows none of it, and Pay a card is refused in words.
 *
 * Everything runs on the frozen demo day, 20 August 2026. The figures come from
 * `fixtures/pay-a-card.ts`, a shape fixture; nothing here pins the application's arithmetic.
 */

const FROZEN = new Date('2026-08-20T12:00:00Z');

async function open(page: Page, path: string): Promise<void> {
  await page.clock.setFixedTime(FROZEN);
  await page.goto(path);
}

const dialog = (page: Page) => page.getByRole('dialog');

/** The phone shows one check-in step at a time: Bills is the third, so walk on to it. */
async function reachCardQuestion(page: Page): Promise<void> {
  const phone = (page.viewportSize()?.width ?? 1280) < 640;
  if (phone) {
    // The stepper replaced the progress bar (#180): the current step's pill names where we are.
    const current = page
      .getByRole('navigation', { name: 'Steps' })
      .locator('[aria-current="step"]');
    for (const reached of ['Categorize', 'Bills']) {
      await page
        .getByRole('button', { name: /^Next:/ })
        .first()
        .click();
      await expect(current).toContainText(reached);
    }
  }
  await expect(page.getByText('Did you pay Travel Card?')).toBeVisible();
}

test.describe('Pay a card, as an owner', () => {
  test.beforeEach(async ({ page }) => {
    await mockApi(page, { session: 'owner', payACard: 'demo' });
  });

  test('offers Pay a card beside Move money and opens on the card that owes most', async ({
    page,
    ui,
  }) => {
    await open(page, '/transactions');

    await expect(page.getByRole('button', { name: 'Move money' })).toBeVisible();
    await page.getByRole('button', { name: 'Pay a card' }).click();

    await expect(dialog(page)).toContainText('Pay a card');
    await expect(dialog(page).getByLabel('Card', { exact: true })).toHaveValue('acc-0003');
    await expect(dialog(page)).toContainText('Owes $318.44');
    await expect(dialog(page).getByLabel('Balance')).toBeChecked();
    // The Travel Card reports a minimum, so it is offered.
    await expect(dialog(page).getByLabel('Minimum')).toBeVisible();
    await expect(dialog(page).getByLabel('Date')).toHaveValue('2026-08-20');
    // Open accounts that are not cards, in the card's currency; not the euro account.
    const sources = await dialog(page).getByLabel('Paid from').locator('option').allTextContents();
    expect(sources.map((text) => text.trim())).toEqual([
      'Choose an account',
      'Everyday Checking',
      'Emergency Fund',
    ]);

    await ui.shot('pay-a-card-dialog-single');
    expect(await ui.a11y('the Pay a card sheet')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('pays one card its minimum, as a string, and says what it did besides', async ({
    page,
    ui,
  }) => {
    const calls = await mockApi(page, { session: 'owner', payACard: 'demo' });
    await open(page, '/transactions');

    await page.getByRole('button', { name: 'Pay a card' }).click();
    await dialog(page).getByLabel('Paid from').selectOption({ label: 'Everyday Checking' });
    await dialog(page).getByLabel('Minimum').check();
    await expect(dialog(page)).toContainText('$35.00');
    await dialog(page).getByRole('button', { name: 'Record payment' }).click();

    const post = calls.find((call) => call.method === 'POST' && call.path === '/api/card-payments');
    expect(post?.body).toEqual({
      fromAccountId: 'acc-0001',
      date: '2026-08-20',
      cards: [{ accountId: 'acc-0003', amount: '35' }],
    });
    const toast = page.getByRole('status').filter({ hasText: 'Paid Travel Card' });
    await expect(toast).toContainText('Paid Travel Card $35.00.');
    await expect(toast).toContainText('Counted in your debt plan.');
    await expect(toast).toContainText('Travel Card payment bill marked paid.');
    await expect(dialog(page)).toHaveCount(0);

    await ui.shot('pay-a-card-toast-single');
    expect(await ui.a11y('Transactions, after Pay a card')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('pays a lump sum: two cards, one account, one date, the total shown', async ({
    page,
    ui,
  }) => {
    const calls = await mockApi(page, { session: 'owner', payACard: 'demo' });
    await open(page, '/transactions');

    await page.getByRole('button', { name: 'Pay a card' }).click();
    await dialog(page).getByRole('button', { name: 'Add another card' }).click();
    await expect(dialog(page).getByLabel('Card', { exact: true }).nth(1)).toHaveValue('acc-0006');
    // The Citi reports no minimum, so its row offers only Balance and Other amount.
    await expect(dialog(page).getByLabel('Minimum')).toHaveCount(1);
    await dialog(page).getByLabel('Paid from').selectOption({ label: 'Everyday Checking' });
    await expect(dialog(page)).toContainText('Total: $568.44');

    await ui.shot('pay-a-card-dialog-lump-sum');
    expect(await ui.a11y('the Pay a card sheet, a lump sum')).toBe(0);
    await ui.noOverflow();

    await dialog(page).getByRole('button', { name: 'Record payment' }).click();
    const post = calls.find((call) => call.method === 'POST' && call.path === '/api/card-payments');
    expect(post?.body).toEqual({
      fromAccountId: 'acc-0001',
      date: '2026-08-20',
      cards: [
        { accountId: 'acc-0003', amount: '318.44' },
        { accountId: 'acc-0006', amount: '250' },
      ],
    });
    const toast = page.getByRole('status').filter({ hasText: 'Paid 2 cards' });
    await expect(toast).toContainText('Paid 2 cards, $568.44 in all.');
    await expect(toast).toContainText('Travel Card: Counted in your debt plan.');
    await expect(toast).toContainText(
      "Citi Gold: Your debt plan wasn't updated: that date isn't one it can take.",
    );

    await ui.shot('pay-a-card-toast-lump-sum');
    expect(await ui.a11y('Transactions, after a lump sum')).toBe(0);
    ui.noErrors();
  });

  test('refuses a missing account and a malformed amount before it asks the server', async ({
    page,
    ui,
  }) => {
    const calls = await mockApi(page, { session: 'owner', payACard: 'demo' });
    await open(page, '/transactions');

    await page.getByRole('button', { name: 'Pay a card' }).click();
    await dialog(page).getByLabel('Other amount').check();
    await dialog(page).getByLabel('Amount to pay').fill('12,5');
    await dialog(page).getByRole('button', { name: 'Record payment' }).click();

    await expect(dialog(page)).toBeVisible();
    expect(calls.some((call) => call.path === '/api/card-payments')).toBe(false);
    await ui.shot('pay-a-card-dialog-invalid');
    expect(await ui.a11y('the Pay a card sheet, invalid')).toBe(0);
    ui.noErrors();
  });

  test('the card page shows what was paid, the minimum, the next due date and the lump sum', async ({
    page,
    ui,
  }) => {
    await open(page, '/accounts/acc-0003/card');

    const figures = page.getByRole('region', { name: 'What this card owes' });
    await expect(figures).toContainText('Paid this month');
    await expect(figures).toContainText('$200.00');
    await expect(figures).toContainText('Paid last month');
    await expect(figures).toContainText('$350.50');
    await expect(figures).toContainText('Minimum payment');
    await expect(figures).toContainText('$35.00');
    await expect(figures).toContainText('Next due');
    await expect(page.getByText('Part of a lump sum')).toHaveCount(1);

    await ui.shot('pay-a-card-card-page');
    expect(await ui.a11y('the card page')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('Pay from says what else it did, from its own response', async ({ page, ui }) => {
    await open(page, '/accounts/acc-0003/card');

    await page.getByRole('button', { name: 'Pay from…' }).click();
    await dialog(page).getByLabel('Pay from').selectOption({ label: 'Everyday Checking' });
    await dialog(page).getByLabel('Amount').fill('50');
    await dialog(page).getByRole('button', { name: 'Record payment' }).click();

    const toast = page.getByRole('status').filter({ hasText: 'Payment of' });
    await expect(toast).toContainText('Counted in your debt plan.');
    await expect(toast).toContainText('Travel Card payment bill marked paid.');
    await ui.shot('pay-a-card-pay-from-toast');
    expect(await ui.a11y('the card page, after Pay from')).toBe(0);
    ui.noErrors();
  });

  test('a debt payment a card payment logged says so, and has nothing to edit', async ({
    page,
    ui,
  }) => {
    await open(page, '/debt-plan/deb-0001?tab=payments');

    const history = page.getByRole('region', { name: 'Payment history' });
    await expect(
      history.locator('text=From a card payment · Everyday Checking >> visible=true').first(),
    ).toBeVisible();
    await expect(
      history.locator('text=/undo the payment on the card/ >> visible=true').first(),
    ).toBeVisible();
    await expect(
      history.getByRole('link', { name: 'Open the card' }).locator('visible=true').first(),
    ).toHaveAttribute('href', '/accounts/acc-0003/card');
    await expect(history.getByRole('button', { name: /^(Edit|Delete)/ })).toHaveCount(0);

    await ui.shot('pay-a-card-debt-payment');
    expect(await ui.a11y('the debt payments, one from a card payment')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('a bill a card payment paid says so, as an automatic match', async ({ page, ui }) => {
    await open(page, '/bills');
    await openPaid(page);

    const row = page.locator('li.occurrence', { hasText: 'Paid by a card payment' });
    await expect(row).toHaveCount(1);
    await expect(row).toContainText('Paid by a card payment · Aug 18');
    await expect(row).toContainText('Matched automatically');

    await ui.shot('pay-a-card-bill-row');
    expect(await ui.a11y('Bills, one paid by a card payment')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('the check-in asks Did you pay, and Not yet puts it away without storing anything', async ({
    page,
    ui,
  }) => {
    const calls = await mockApi(page, { session: 'owner', payACard: 'demo' });
    await open(page, '/check-in');
    await reachCardQuestion(page);

    const travel = page.locator('section', { hasText: 'Did you pay Travel Card?' }).last();
    await expect(travel).toContainText('It owes $318.44, due Aug 28, 2026.');
    await expect(travel).toContainText('The minimum is $35.00.');
    await expect(page.getByText('Did you pay Citi Gold?')).toBeVisible();

    await ui.shot('pay-a-card-check-in');
    expect(await ui.a11y('the check-in, Did you pay')).toBe(0);
    await ui.noOverflow();

    const writes = calls.length;
    await travel.getByRole('button', { name: /Not yet/ }).click();
    await expect(page.getByText('Did you pay Travel Card?')).toHaveCount(0);
    await expect(page.getByText('Did you pay Citi Gold?')).toBeVisible();
    // Nothing was sent: Not yet is this page's own.
    expect(calls.slice(writes).filter((call) => call.method !== 'GET')).toEqual([]);
    ui.noErrors();
  });

  test('Pay it now opens Pay a card on that card, and the question goes once it is paid', async ({
    page,
    ui,
  }) => {
    const calls = await mockApi(page, { session: 'owner', payACard: 'demo' });
    await open(page, '/check-in');
    await reachCardQuestion(page);

    await page
      .locator('section', { hasText: 'Did you pay Citi Gold?' })
      .last()
      .getByRole('button', { name: /Pay it now/ })
      .click();
    await expect(dialog(page).getByLabel('Card', { exact: true })).toHaveValue('acc-0006');
    await dialog(page).getByLabel('Paid from').selectOption({ label: 'Everyday Checking' });
    await dialog(page).getByRole('button', { name: 'Record payment' }).click();

    const post = calls.find((call) => call.method === 'POST' && call.path === '/api/card-payments');
    expect(post?.body).toMatchObject({ cards: [{ accountId: 'acc-0006', amount: '250' }] });
    await expect(page.getByText('Paid Citi Gold $250.00.')).toBeVisible();
    await expect(page.getByText('Did you pay Citi Gold?')).toHaveCount(0);
    await ui.shot('pay-a-card-check-in-paid');
    expect(await ui.a11y('the check-in, after paying a card')).toBe(0);
    ui.noErrors();
  });
});

test.describe('Pay a card, as a viewer', () => {
  test.beforeEach(async ({ page }) => {
    await mockApi(page, { session: 'viewer', payACard: 'demo' });
  });

  test('sees every figure and none of the actions', async ({ page, ui }) => {
    await open(page, '/transactions');
    await expect(page.getByRole('button', { name: 'Pay a card' })).toHaveCount(0);
    await expect(page.getByRole('button', { name: 'Move money' })).toHaveCount(0);

    await page.goto('/accounts/acc-0003/card');
    await expect(page.getByText('Paid this month')).toBeVisible();
    await expect(page.getByText('Part of a lump sum')).toBeVisible();
    await expect(page.getByRole('button', { name: 'Pay from…' })).toHaveCount(0);
    await expect(page.getByRole('button', { name: /^Undo/ })).toHaveCount(0);

    await page.goto('/check-in');
    await reachCardQuestion(page);
    await expect(page.getByRole('button', { name: /Pay it now/ })).toHaveCount(0);
    await expect(page.getByRole('button', { name: /Not yet/ })).toHaveCount(0);

    await ui.shot('pay-a-card-viewer-check-in');
    expect(await ui.a11y('the check-in, a viewer')).toBe(0);
    ui.noErrors();
  });
});

test.describe('Pay a card, against a server a release behind', () => {
  test.beforeEach(async ({ page }) => {
    await mockApi(page, { session: 'owner' });
  });

  test('draws none of the new figures, rows or questions', async ({ page, ui }) => {
    await open(page, '/accounts/acc-0003/card');
    await expect(page.getByRole('heading', { name: /Travel Card/ })).toBeVisible();
    await expect(page.getByText('Paid this month')).toHaveCount(0);
    await expect(page.getByText('Minimum payment')).toHaveCount(0);
    await expect(page.getByText('Part of a lump sum')).toHaveCount(0);

    await page.goto('/debt-plan/deb-0001?tab=payments');
    await expect(page.getByText('Payment history')).toBeVisible();
    await expect(page.getByText(/From a card payment/)).toHaveCount(0);

    await page.goto('/bills');
    await expect(page.getByText('Paid by a card payment')).toHaveCount(0);

    await ui.shot('pay-a-card-older-server');
    ui.noErrors();
  });

  test('refuses Pay a card in words, and keeps the sheet open', async ({ page, ui }) => {
    await open(page, '/transactions');
    await page.getByRole('button', { name: 'Pay a card' }).click();
    await dialog(page).getByLabel('Paid from').selectOption({ label: 'Everyday Checking' });
    await dialog(page).getByRole('button', { name: 'Record payment' }).click();

    await expect(dialog(page).getByRole('alert')).toBeVisible();
    await expect(dialog(page)).toBeVisible();
    await ui.shot('pay-a-card-older-server-refused');
    expect(await ui.a11y('the Pay a card sheet, refused')).toBe(0);
    ui.noErrors();
  });
});

test.describe('Pay a card, in the dark theme', () => {
  test.beforeEach(async ({ page }) => {
    await mockApi(page, { session: 'owner', payACard: 'demo' });
    await page.addInitScript(() => localStorage.setItem('budget-owl.theme', 'dark'));
  });

  test('the lump-sum sheet and its toast stay legible', async ({ page, ui }) => {
    await open(page, '/transactions');
    await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');
    await page.getByRole('button', { name: 'Pay a card' }).click();
    await dialog(page).getByRole('button', { name: 'Add another card' }).click();
    await dialog(page).getByLabel('Paid from').selectOption({ label: 'Everyday Checking' });
    await ui.shot('pay-a-card-dialog-lump-sum-dark');
    expect(await ui.a11y('the Pay a card sheet, in dark')).toBe(0);
    await ui.noOverflow();

    await dialog(page).getByRole('button', { name: 'Record payment' }).click();
    await expect(page.getByText('Paid 2 cards, $568.44 in all.')).toBeVisible();
    await ui.shot('pay-a-card-toast-lump-sum-dark');
    expect(await ui.a11y('Transactions, after a lump sum, in dark')).toBe(0);
    ui.noErrors();
  });

  test('the card page, the check-in question and the bill row stay legible', async ({
    page,
    ui,
  }) => {
    await open(page, '/accounts/acc-0003/card');
    await expect(page.getByText('Paid this month')).toBeVisible();
    await ui.shot('pay-a-card-card-page-dark');
    expect(await ui.a11y('the card page, in dark')).toBe(0);

    await page.goto('/check-in');
    await reachCardQuestion(page);
    await ui.shot('pay-a-card-check-in-dark');
    expect(await ui.a11y('the check-in, in dark')).toBe(0);

    await page.goto('/bills');
    await openPaid(page);
    await expect(page.getByText('Paid by a card payment · Aug 18')).toBeVisible();
    await ui.shot('pay-a-card-bill-row-dark');
    expect(await ui.a11y('Bills, in dark')).toBe(0);
    ui.noErrors();
  });
});
