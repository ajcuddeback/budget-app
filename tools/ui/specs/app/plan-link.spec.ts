import { detailPanel, openLedger, openRow, panelRow } from '../../helpers/ledger.js';
import { mockApi } from '../../helpers/mock-api.js';
import { expect, test, type Page } from '../../helpers/ui-test.js';

type Locator = import('@playwright/test').Locator;

/** Council tax's row this month: a row per occurrence since the redesign (A). */
const councilTax = (page: Page) =>
  page
    .getByRole('region', { name: 'Your bills' })
    .getByRole('listitem')
    .filter({ has: page.getByText('Council tax', { exact: true }) })
    .first();

/** Opens the row's More, where the corrections are (it was "Correct this"). */
const openMore = (row: Locator) =>
  row.locator('summary').filter({ hasText: 'More for Council tax' }).click();

/**
 * Attaching a recorded transaction to the bill or paycheck it paid (#112):
 * `docs/features/bills-and-income.md`, "Attaching an existing transaction".
 *
 * The rules these assertions hold in place:
 *
 * - **Nothing is asked after a save.** The question is the form's "Pays a bill" field (see
 *   `plan-link-at-save.spec.ts`); a saved row is linked later from its detail panel's "Match to a
 *   bill or debt", which opens the question inside the panel, with Back.
 * - **Only the server's suggestion is preselected**; the UI never ranks.
 * - **A link writes no second transaction.** The POST carries a bill and a date, or a paycheck and
 *   a date, never an amount.
 * - **A VIEWER is offered nothing to click.**
 */

/** The pending grocery row: spending nothing owns yet. */
const PENDING_GROCERIES = 'Greenfield Market, minus $92.15';

/**
 * Opens a row's panel and its match row, which replaces the panel's rows: "Match to a bill or
 * debt" for money out, "Match to a paycheck" for money in (0.10.2).
 */
async function matchFrom(
  page: Page,
  row: string,
  label = 'Match to a bill or debt',
): Promise<void> {
  const panel = await openRow(page, row);
  await panelRow(panel, label).click();
}

test.describe('is this a bill? from a row, as an owner', () => {
  test('asks from the row, preselects the suggestion, and links with a remembered rule', async ({
    page,
    ui,
  }) => {
    const calls = await mockApi(page, { session: 'owner' });
    await openLedger(page);

    await matchFrom(page, PENDING_GROCERIES);

    // The question opens inside the detail panel, in place of its rows.
    const panel = detailPanel(page).getByRole('region', { name: 'Is this a bill?' });
    await expect(panel).toBeVisible();
    await expect(panelRow(detailPanel(page), 'What was it?')).toHaveCount(0);
    // The suggestion is the server's and only the server's: an amount that fits suggests nothing.
    await expect(panel.getByRole('radio', { checked: true })).toHaveCount(0);
    await panel.getByLabel(/Council tax/).check();
    await panel.getByLabel(/Remember: Greenfield Market charges of about/).check();
    await ui.shot('plan-link-bill-question');
    await panel.getByRole('button', { name: 'Mark bill paid' }).click();

    await expect(panel).toHaveCount(0);
    await expect(
      page.getByRole('status').filter({ hasText: 'The bill is marked paid' }),
    ).toBeVisible();
    // Linked, the panel is back on the row's own rows.
    await expect(panelRow(detailPanel(page), 'What was it?')).toBeVisible();
    const link = calls.find((call) => call.path === '/api/transactions/txn-0010/plan-link');
    expect(link?.body).toEqual({ billId: 'bil-0004', dueDate: '2026-08-10', rememberRule: true });

    expect(await ui.a11y('plan link, after linking')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('Back leaves the question unanswered and returns to the panel, linking nothing', async ({
    page,
  }) => {
    const calls = await mockApi(page, { session: 'owner' });
    await openLedger(page);

    await matchFrom(page, PENDING_GROCERIES);
    const panel = detailPanel(page);
    await expect(panel.getByRole('region', { name: 'Is this a bill?' })).toBeVisible();
    await panel.getByRole('button', { name: 'Back' }).click();

    await expect(panel.getByRole('region', { name: 'Is this a bill?' })).toHaveCount(0);
    await expect(panelRow(panel, 'Match to a bill or debt')).toBeVisible();
    expect(calls.some((call) => call.path.endsWith('/plan-link'))).toBe(false);
  });

  test('asks about a paycheck for money in, from the row, with no remember choice', async ({
    page,
    ui,
  }) => {
    const calls = await mockApi(page, { session: 'owner' });
    await openLedger(page);

    await matchFrom(page, 'Northwind Systems', 'Match to a paycheck');

    const panel = page.getByRole('region', { name: 'Is this a paycheck you expected?' });
    await expect(panel.getByLabel(/Salary/)).toBeChecked();
    await expect(panel.getByLabel(/^Remember/)).toHaveCount(0);
    await ui.shot('plan-link-paycheck-question');

    await panel.getByRole('button', { name: 'Mark paycheck received' }).click();
    const link = calls.find((call) => call.path.endsWith('/plan-link'));
    expect(link?.body).toEqual({ incomeSourceId: 'inc-0001', payDate: '2026-08-28' });
    await expect(page.getByRole('status').filter({ hasText: 'marked received' })).toBeVisible();
    ui.noErrors();
  });

  test('shows what a linked row counts as, with Unlink', async ({ page, ui }) => {
    const calls = await mockApi(page, { session: 'owner' });
    await openLedger(page);

    await matchFrom(page, 'Fairview Lettings');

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
    await openLedger(page);
    await matchFrom(page, 'Fairview Lettings');
    await page.getByRole('button', { name: 'Unlink' }).click();

    await expect(page.getByRole('alert')).toContainText('Un-pay the bill on Budget');
    await ui.shot('plan-link-recorded-by-bill');
    expect(await ui.a11y('plan link, refused')).toBe(0);
    ui.noErrors();
  });
});

test.describe('plan link, as a viewer', () => {
  test('offers nothing to click', async ({ page }) => {
    await mockApi(page, { session: 'viewer' });
    await openLedger(page);

    const panel = await openRow(page, PENDING_GROCERIES);
    // The row says what it would match, as text, and is not a button.
    await expect(panel.getByText('Match to a bill or debt')).toBeVisible();
    await expect(panelRow(panel, 'Match to a bill or debt')).toHaveCount(0);
    await expect(page.getByRole('region', { name: 'Is this a bill?' })).toHaveCount(0);
    await page.goto('/bills');
    // The corrections live under a row's More (Redesign A): open it, so "none" means none.
    const bill = councilTax(page);
    await openMore(bill);
    await expect(bill.getByRole('button', { name: /Amount history/ })).toBeVisible();
    await expect(
      page.getByRole('button', { name: 'Use a transaction already recorded' }),
    ).toHaveCount(0);
  });
});

test.describe('use a transaction already recorded, on Bills', () => {
  test('lists nearby unowned spending and links the chosen one', async ({ page, ui }) => {
    const calls = await mockApi(page, { session: 'owner' });
    await page.goto('/bills');

    const bill = councilTax(page);
    await openMore(bill);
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
    // Mark paid's own request, naming the transaction: the amount and date are its own.
    const link = calls.find(
      (call) => call.method === 'PUT' && /\/api\/bills\/bil-0004\/occurrences\//.test(call.path),
    );
    expect(link?.body).toEqual({
      status: 'PAID',
      today: expect.stringMatching(/^\d{4}-\d{2}-\d{2}$/),
      transactionId: 'txn-5001',
      requireTransaction: true,
    });
    await expect(
      page.getByRole('status').filter({ hasText: 'The bill is marked paid' }),
    ).toBeVisible();
    ui.noErrors();
  });

  test('is also offered beside Paid from, in the other-amount sheet', async ({ page }) => {
    await mockApi(page, { session: 'owner' });
    await page.goto('/bills');
    const bill = councilTax(page);
    await openMore(bill);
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
    await openLedger(page);
    await matchFrom(page, PENDING_GROCERIES);
    await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');
    await expect(page.getByRole('region', { name: 'Is this a bill?' })).toBeVisible();
    await ui.shot('plan-link-bill-question-dark');
    expect(await ui.a11y('plan link in dark')).toBe(0);

    await page.goto('/bills');
    const bill = councilTax(page);
    await openMore(bill);
    await bill.getByRole('button', { name: 'Use a transaction already recorded' }).click();
    await expect(page.getByRole('dialog').getByText('Greenfield Market')).toBeVisible();
    await ui.shot('bills-use-transaction-dark');
    expect(await ui.a11y('use a transaction in dark')).toBe(0);
    ui.noErrors();
  });
});
