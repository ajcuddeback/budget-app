import type { Page } from '@playwright/test';
import { mockApi } from '../../helpers/mock-api.js';
import { expect, test } from '../../helpers/ui-test.js';

/**
 * Attaching a recorded transaction to the bill or paycheck it paid (#112):
 * `docs/features/bills-and-income.md`, "Attaching an existing transaction".
 *
 * The rules these assertions hold in place:
 *
 * - **The question is asked once the transaction is saved**, inline, and can be ignored.
 * - **Only the server's suggestion is preselected**; the UI never ranks.
 * - **A link writes no second transaction.** The POST carries a bill and a date, or a paycheck and
 *   a date, never an amount.
 * - **A VIEWER is offered nothing to click.**
 */

async function recordSpend(page: Page, amount: string, payee: string): Promise<void> {
  await page.goto('/transactions');
  await page.getByRole('button', { name: 'Record a transaction' }).click();
  const dialog = page.getByRole('dialog');
  await dialog.getByLabel('Amount').fill(amount);
  await dialog.getByLabel('Who it was with').fill(payee);
  await dialog.getByRole('button', { name: 'Save' }).click();
  await expect(page.getByRole('dialog')).toHaveCount(0);
}

test.describe('is this a bill? after recording, as an owner', () => {
  test('asks after the save, preselects the suggestion, and links with a remembered rule', async ({
    page,
    ui,
  }) => {
    const calls = await mockApi(page, { session: 'owner' });
    await recordSpend(page, '186.00', 'Council');

    const panel = page.getByRole('region', { name: 'Is this a bill?' });
    await expect(panel).toBeVisible();
    await expect(panel.getByLabel(/Council tax/)).toBeChecked();
    await expect(panel.getByLabel(/Cleaner/)).not.toBeChecked();
    await expect(panel.getByLabel('Remember this for Council')).toBeVisible();
    await ui.shot('plan-link-bill-question');

    await panel.getByLabel('Remember this for Council').check();
    await panel.getByRole('button', { name: 'Mark bill paid' }).click();

    await expect(panel).toHaveCount(0);
    await expect(
      page.getByRole('status').filter({ hasText: 'The bill is marked paid' }),
    ).toBeVisible();
    const link = calls.find((call) => call.path === '/api/transactions/txn-0099/plan-link');
    expect(link?.body).toEqual({ billId: 'bil-0004', dueDate: '2026-08-10', rememberRule: true });

    await ui.shot('plan-link-bill-linked');
    expect(await ui.a11y('plan link, after linking')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('preselects nothing when no bill fits, and "Not now" leaves the transaction alone', async ({
    page,
    ui,
  }) => {
    const calls = await mockApi(page, { session: 'owner' });
    await recordSpend(page, '12.00', 'Corner Shop');

    const panel = page.getByRole('region', { name: 'Is this a bill?' });
    await expect(panel.getByRole('radio', { checked: true })).toHaveCount(0);
    await expect(panel.getByRole('button', { name: 'Mark bill paid' })).toBeDisabled();
    await ui.shot('plan-link-no-suggestion');
    expect(await ui.a11y('plan link, nothing suggested')).toBe(0);

    await panel.getByRole('button', { name: 'Not now' }).click();
    await expect(panel).toHaveCount(0);
    expect(calls.some((call) => call.path.endsWith('/plan-link'))).toBe(false);
    ui.noErrors();
  });

  test('asks about a paycheck for money in, from the row, with no remember choice', async ({
    page,
    ui,
  }) => {
    const calls = await mockApi(page, { session: 'owner' });
    await page.goto('/transactions');

    await page
      .locator('.ledger')
      .getByRole('listitem')
      .filter({ hasText: 'Northwind Systems' })
      .getByRole('button', { name: /Link to a paycheck/ })
      .click();

    const panel = page.getByRole('region', { name: 'Is this a paycheck you expected?' });
    await expect(panel.getByLabel(/Salary/)).toBeChecked();
    await expect(panel.getByLabel(/Remember this for/)).toHaveCount(0);
    await ui.shot('plan-link-paycheck-question');

    await panel.getByRole('button', { name: 'Mark paycheck received' }).click();
    const link = calls.find((call) => call.path.endsWith('/plan-link'));
    expect(link?.body).toEqual({ incomeSourceId: 'inc-0001', payDate: '2026-08-28' });
    await expect(page.getByRole('status').filter({ hasText: 'marked received' })).toBeVisible();
    ui.noErrors();
  });

  test('shows what a linked row counts as, with Unlink', async ({ page, ui }) => {
    const calls = await mockApi(page, { session: 'owner' });
    await page.goto('/transactions');

    await page
      .locator('.ledger')
      .getByRole('listitem')
      .filter({ hasText: 'Bill: Rent' })
      .getByRole('button', { name: /See bill link/ })
      .click();

    const panel = page.getByRole('region', { name: 'Counted in your plan' });
    await expect(panel).toContainText('Counted as the Rent bill');
    await ui.shot('plan-link-linked');
    expect(await ui.a11y('plan link, linked')).toBe(0);

    await panel.getByRole('button', { name: 'Unlink' }).click();
    expect(calls.some((call) => call.method === 'DELETE' && call.path.endsWith('/plan-link'))).toBe(
      true,
    );
    await expect(page.getByRole('status').filter({ hasText: 'Unlinked' })).toBeVisible();
    ui.noErrors();
  });

  test('says a bill recorded it when unlinking is refused', async ({ page, ui }) => {
    await mockApi(page, { session: 'owner' });
    await page.route('**/api/transactions/*/plan-link', (route) =>
      route.request().method() === 'DELETE'
        ? route.fulfill({
            status: 409,
            contentType: 'application/problem+json',
            body: JSON.stringify({
              status: 409,
              code: 'transaction-recorded-by-bill',
              title: 'A bill recorded this transaction',
            }),
          })
        : route.fallback(),
    );
    await page.goto('/transactions');
    await page
      .locator('.ledger')
      .getByRole('listitem')
      .filter({ hasText: 'Bill: Rent' })
      .getByRole('button', { name: /See bill link/ })
      .click();
    await page.getByRole('button', { name: 'Unlink' }).click();

    await expect(page.getByRole('alert')).toContainText('Un-pay the bill on Budget');
    await ui.shot('plan-link-recorded-by-bill');
    expect(await ui.a11y('plan link, refused')).toBe(0);
    ui.noErrors();
  });
});

test.describe('a bill that pays a debt', () => {
  test('asks the check-in debt question and records the payment when ticked', async ({
    page,
    ui,
  }) => {
    const calls = await mockApi(page, { session: 'owner' });
    await recordSpend(page, '342.00', 'Ally Auto');

    const panel = page.getByRole('region', { name: 'Is this a bill?' });
    const record = panel.getByLabel('Also record this against Car loan');
    await expect(record).not.toBeChecked();
    await record.check();
    await ui.shot('plan-link-debt-prompt');
    expect(await ui.a11y('plan link, debt prompt')).toBe(0);
    await panel.getByRole('button', { name: 'Mark bill paid' }).click();

    const link = calls.find((call) => call.path.endsWith('/plan-link'));
    expect(link?.body).toEqual({
      billId: 'bil-0008',
      dueDate: '2026-08-05',
      recordDebtPayment: true,
    });
    await expect(page.getByRole('status').filter({ hasText: 'debt payment is recorded' })).toBeVisible();
    ui.noErrors();
  });
});

test.describe('plan link, as a viewer', () => {
  test('offers nothing to click', async ({ page }) => {
    await mockApi(page, { session: 'viewer' });
    await page.goto('/transactions');

    await expect(page.locator('.ledger').getByText('Greenfield Market').first()).toBeVisible();
    await expect(page.getByRole('button', { name: /Link to a/ })).toHaveCount(0);
    await page.goto('/bills');
    await expect(
      page.getByRole('button', { name: 'Use a transaction already recorded' }),
    ).toHaveCount(0);
  });
});

test.describe('use a transaction already recorded, on Bills', () => {
  test('lists nearby unowned spending and links the chosen one', async ({ page, ui }) => {
    const calls = await mockApi(page, { session: 'owner' });
    await page.goto('/bills');

    const bill = page
      .getByRole('region', { name: 'Your bills' })
      .getByRole('listitem')
      .filter({ hasText: 'Council tax' })
      .first();
    await bill.getByText('Correct this').first().click();
    await bill.getByRole('button', { name: 'Use a transaction already recorded' }).click();

    const dialog = page.getByRole('dialog');
    await expect(
      dialog.getByRole('heading', { name: 'Use a transaction already recorded' }),
    ).toBeVisible();
    await expect(dialog.getByText('Greenfield Market')).toBeVisible();
    await expect(dialog.getByText('Corner Kitchen')).toBeVisible();

    await ui.shot('bills-use-transaction');
    expect(await ui.a11y('use a transaction dialog')).toBe(0);
    await ui.noOverflow();

    await dialog.getByRole('button', { name: /Use Greenfield Market/ }).click();
    const link = calls.find((call) => call.path.endsWith('/plan-link'));
    expect(link?.path).toBe('/api/transactions/txn-5001/plan-link');
    expect(link?.body).toEqual({
      billId: 'bil-0004',
      dueDate: expect.stringMatching(/^\d{4}-\d{2}-10$/),
    });
    await expect(
      page.getByRole('status').filter({ hasText: 'The bill is marked paid' }),
    ).toBeVisible();
    ui.noErrors();
  });

  test('is also offered beside Paid from, in the other-amount sheet', async ({ page }) => {
    await mockApi(page, { session: 'owner' });
    await page.goto('/bills');
    const bill = page
      .getByRole('region', { name: 'Your bills' })
      .getByRole('listitem')
      .filter({ hasText: 'Council tax' })
      .first();
    await bill.getByText('Correct this').first().click();
    await bill.getByRole('button', { name: 'Paid a different amount' }).click();

    await page
      .getByRole('dialog')
      .getByRole('button', { name: 'Use a transaction already recorded' })
      .click();
    await expect(
      page.getByRole('dialog').getByRole('heading', { name: 'Use a transaction already recorded' }),
    ).toBeVisible();
  });
});

test.describe('plan link, in the dark theme', () => {
  test.beforeEach(async ({ page }) => {
    await mockApi(page, { session: 'owner' });
    await page.addInitScript(() => localStorage.setItem('budget-owl.theme', 'dark'));
  });

  test('the question and the picker stay legible', async ({ page, ui }) => {
    await recordSpend(page, '186.00', 'Council');
    await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');
    await expect(page.getByRole('region', { name: 'Is this a bill?' })).toBeVisible();
    await ui.shot('plan-link-bill-question-dark');
    expect(await ui.a11y('plan link in dark')).toBe(0);

    await page.goto('/bills');
    const bill = page
      .getByRole('region', { name: 'Your bills' })
      .getByRole('listitem')
      .filter({ hasText: 'Council tax' })
      .first();
    await bill.getByText('Correct this').first().click();
    await bill.getByRole('button', { name: 'Use a transaction already recorded' }).click();
    await expect(page.getByRole('dialog').getByText('Greenfield Market')).toBeVisible();
    await ui.shot('bills-use-transaction-dark');
    expect(await ui.a11y('use a transaction in dark')).toBe(0);
    ui.noErrors();
  });
});
