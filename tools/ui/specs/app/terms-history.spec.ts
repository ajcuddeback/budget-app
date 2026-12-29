import type { Page } from '@playwright/test';
import { DEMO_DEBT_STATES, DEMO_DEBT_STATE_DETAIL } from '../../fixtures/demo-data.js';
import { mockApi } from '../../helpers/mock-api.js';
import { expect, test } from '../../helpers/ui-test.js';

/**
 * Bill amounts and debt terms change from a date: `docs/features/bills-and-income.md`, "Bill and
 * debt terms change from a date" (#61, ADR-0056).
 *
 * What these hold in place, so a later redesign cannot quietly drop it:
 *
 * - **"From when?" is asked only when something dated changed**, and the date goes in the request
 *   only then. The server answers 400 to a date with nothing to date.
 * - **The history says only what changed**, newest first, with the first row as the start.
 * - **A VIEWER reads the history and has no form and no Remove.** Each is under the row's More.
 * - **A server a release behind (404) draws no history**, and nothing else on the screen breaks.
 *
 * Phone (`bil-0003`) has one past amount change, Rent a scheduled one; the answered mortgage
 * (`deb-9003`) has an escrow rise from January 2027. See `fixtures/terms-history.ts`.
 */

/**
 * Serves the second household's debts with the mortgage added and its change scheduled, as the
 * list reads it. The totals are the fixture's own and do not count the mortgage: this check is
 * about the line under its name, not about the arithmetic.
 */
async function serveMortgageInList(page: Page): Promise<void> {
  await page.route('**/api/debts?*', (route) =>
    route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify({
        ...DEMO_DEBT_STATES,
        debts: [
          ...DEMO_DEBT_STATES.debts,
          { ...DEMO_DEBT_STATE_DETAIL['deb-9003'].debt, nextTermsChange: '2027-01' },
        ],
      }),
    }),
  );
}

/** The mortgage has no payments in the fixtures; the shared mock holds its detail and not its history. */
async function serveMortgagePayments(page: Page): Promise<void> {
  await page.route('**/api/debts/deb-9003/payments*', (route) =>
    route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify({ content: [], page: 0, size: 50, totalElements: 0, totalPages: 0 }),
    }),
  );
}

/**
 * August 2026, with every paid row shown: Phone and Rent are both settled that month, and Paid
 * shows the latest three until Show all (Redesign A).
 */
async function openBills(page: Page): Promise<void> {
  await page.goto('/bills?period=2026-08');
  await expect(page.getByRole('region', { name: 'Paid', exact: true })).toBeVisible();
  const showAll = page.getByRole('button', { name: /^Show all/ });
  if (await showAll.isVisible()) {
    await showAll.click();
  }
}

const billsRegion = (page: Page) => page.getByRole('region', { name: 'Your bills' });
const billNamed = (page: Page, name: string) =>
  billsRegion(page)
    .getByRole('listitem')
    .filter({ has: page.getByText(name, { exact: true }) })
    .first();

/** Opens a bill row's More, where its facts and its own controls are (Redesign A). */
async function openMore(page: Page, name: string): Promise<void> {
  await billNamed(page, name).locator('summary').filter({ hasText: `More for ${name}` }).click();
}

/** Opens the bill's form from Edit, under its row's More. */
async function editBill(page: Page, name: string): Promise<void> {
  await openMore(page, name);
  await billNamed(page, name).getByRole('button', { name: 'Edit', exact: true }).click();
}

/** Scrolls the open dialog to its end, so a full-page capture shows what is at the bottom of it. */
async function scrollDialogToEnd(page: Page): Promise<void> {
  await page.getByRole('dialog').evaluate((dialog) => dialog.scrollTo(0, dialog.scrollHeight));
}

test.describe('a bill whose amount changes from a date, as an owner', () => {
  test.beforeEach(async ({ page }) => {
    await mockApi(page, { session: 'owner', scheduledTerms: true });
  });

  test('asks from when only once the amount has changed', async ({ page, ui }) => {
    const calls = await mockApi(page, { session: 'owner', scheduledTerms: true });
    await openBills(page);
    await editBill(page, 'Phone');
    const dialog = page.getByRole('dialog');

    // Nothing dated has changed, so nothing is asked.
    await expect(dialog).not.toContainText('From when?');
    await dialog.getByLabel('Name').fill('Mobile phone');
    await expect(dialog).not.toContainText('From when?');

    await dialog.getByLabel('Amount', { exact: true }).fill('130');
    await expect(dialog).toContainText('From when?');
    const from = dialog.getByLabel('From when?');
    // A date, defaulting to today; earlier dates are allowed down to 1900.
    await expect(from).toHaveValue(/^\d{4}-\d{2}-\d{2}$/);
    await expect(from).toHaveAttribute('min', '1900-01-01');
    await from.fill('2026-09-01');

    await scrollDialogToEnd(page);
    await ui.shot('terms-bill-from-when');
    expect(await ui.a11y('the bill dialog, from when')).toBe(0);
    await ui.noOverflow();

    await dialog.getByRole('button', { name: 'Save' }).click();
    await expect.poll(() => calls.some((call) => call.method === 'PATCH')).toBe(true);
    const patch = calls.find(
      (call) => call.method === 'PATCH' && call.path === '/api/bills/bil-0003',
    )!;
    expect(patch.body).toMatchObject({ expectedAmount: '130', effectiveFrom: '2026-09-01' });
    ui.noErrors();
  });

  test('sends no date for an edit that changes nothing a bill dates', async ({ page }) => {
    const calls = await mockApi(page, { session: 'owner', scheduledTerms: true });
    await openBills(page);
    await editBill(page, 'Phone');
    const dialog = page.getByRole('dialog');

    await dialog.getByLabel('Name').fill('Mobile phone');
    await dialog.getByRole('button', { name: 'Save' }).click();

    await expect.poll(() => calls.some((call) => call.method === 'PATCH')).toBe(true);
    const patch = calls.find((call) => call.method === 'PATCH')!;
    expect(patch.body).toMatchObject({ name: 'Mobile phone' });
    expect(patch.body).not.toHaveProperty('effectiveFrom');
  });

  test('lists the amount history newest first and removes a change after asking', async ({
    page,
    ui,
  }) => {
    const calls = await mockApi(page, { session: 'owner', scheduledTerms: true });
    await openBills(page);
    await editBill(page, 'Phone');
    const dialog = page.getByRole('dialog');

    const history = dialog.getByRole('list', { name: 'Amount history' });
    const rows = history.getByRole('listitem');
    await expect(rows).toHaveCount(2);
    await expect(rows.nth(0)).toContainText('From Jul 1, 2026');
    await expect(rows.nth(0)).toContainText('$110.00 → $120.00');
    await expect(rows.nth(1)).toContainText('From the start');
    // The first row has always applied: nothing to remove.
    await expect(rows.nth(1).getByRole('button')).toHaveCount(0);

    await scrollDialogToEnd(page);
    await ui.shot('terms-bill-amount-history');
    expect(await ui.a11y('the bill dialog, amount history')).toBe(0);

    await rows
      .nth(0)
      .getByRole('button', { name: /Remove/ })
      .click();
    const confirm = page.getByRole('dialog').filter({ hasText: 'Remove this change?' });
    await ui.shot('terms-bill-remove-confirm');
    await confirm.getByRole('button', { name: 'Remove' }).click();

    await expect.poll(() => calls.some((call) => call.method === 'DELETE')).toBe(true);
    expect(calls.find((call) => call.method === 'DELETE')?.path).toBe(
      '/api/bills/bil-0003/terms/bt-0003-1',
    );
    // One row left: the history has nothing to say about changes any more.
    await expect(page.getByRole('list', { name: 'Amount history' })).toHaveCount(0);
    ui.noErrors();
  });

  test('says a change is already scheduled, small, under the bill', async ({ page, ui }) => {
    await openBills(page);

    // A bill's facts are under its row's More (Redesign A), the scheduled change among them.
    await openMore(page, 'Rent');
    await expect(billNamed(page, 'Rent').getByText('Changes from Jan 1, 2027')).toBeVisible();
    await openMore(page, 'Phone');
    await expect(billNamed(page, 'Phone')).not.toContainText('Changes from');

    await ui.shot('terms-bill-changes-from');
    expect(await ui.a11y('bills, a change scheduled')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });
});

test.describe('a bill whose amount changes from a date, as a viewer', () => {
  test('reads the history, with no form and no Remove', async ({ page, ui }) => {
    await mockApi(page, { session: 'viewer', scheduledTerms: true });
    await openBills(page);

    await openMore(page, 'Phone');
    await billNamed(page, 'Phone')
      .getByRole('button', { name: /Amount history/ })
      .click();
    const dialog = page.getByRole('dialog');
    await expect(dialog).toContainText('$110.00 → $120.00');
    await expect(dialog).toContainText('From the start');
    await expect(dialog.getByRole('button', { name: /Remove/ })).toHaveCount(0);
    await expect(dialog.getByLabel('Amount', { exact: true })).toHaveCount(0);
    await expect(page.getByRole('button', { name: 'Edit' })).toHaveCount(0);

    await ui.shot('terms-bill-history-viewer');
    expect(await ui.a11y('the amount history, as a viewer')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });
});

test.describe('a server a release behind', () => {
  test('draws no history and leaves the bill dialog alone', async ({ page, ui }) => {
    await mockApi(page, { session: 'owner', termsHistory: 'unsupported' });
    await openBills(page);
    await editBill(page, 'Phone');
    const dialog = page.getByRole('dialog');

    await expect(dialog.getByLabel('Amount', { exact: true })).toBeVisible();
    await expect(dialog).not.toContainText('Amount history');
    // And nothing says a change is scheduled: the field is simply absent.
    await expect(page.locator('body')).not.toContainText('Changes from');
    ui.noErrors();
  });

  test('draws no section on a debt either', async ({ page, ui }) => {
    await mockApi(page, { session: 'owner', termsHistory: 'unsupported' });
    await page.goto('/debt-plan/deb-0001?tab=terms');

    await expect(page.getByRole('region', { name: 'Loan terms' })).toBeVisible();
    await expect(page.getByRole('region', { name: 'Changes over time' })).toHaveCount(0);
    ui.noErrors();
  });
});

test.describe('a debt whose terms change from a month, as an owner', () => {
  test.beforeEach(async ({ page }) => {
    await mockApi(page, { session: 'owner', scheduledTerms: true });
  });

  test('lists the changes over time and says the next one in the header', async ({ page, ui }) => {
    await serveMortgagePayments(page);
    await page.goto('/debt-plan/deb-9003?tab=terms');

    await expect(page.getByRole('heading', { level: 1, name: 'Mortgage' })).toBeVisible();
    await expect(page.locator('main')).toContainText('Changes from January 2027');
    const section = page.getByRole('region', { name: 'Changes over time' });
    const rows = section.getByRole('listitem');
    await expect(rows).toHaveCount(2);
    await expect(rows.nth(0)).toContainText('From January 2027');
    await expect(rows.nth(0)).toContainText('escrow $600.00 → $650.00');
    await expect(rows.nth(1)).toContainText('From the start');
    await expect(rows.nth(1).getByRole('button')).toHaveCount(0);

    await ui.shot('terms-debt-changes-over-time');
    expect(await ui.a11y('the debt terms tab, changes over time')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('removes a change after asking, and the header stops announcing it', async ({
    page,
    ui,
  }) => {
    const calls = await mockApi(page, { session: 'owner', scheduledTerms: true });
    await serveMortgagePayments(page);
    await page.goto('/debt-plan/deb-9003?tab=terms');
    const section = page.getByRole('region', { name: 'Changes over time' });

    await section.getByRole('button', { name: /Remove/ }).click();
    const confirm = page.getByRole('dialog');
    await expect(confirm).toContainText('Remove this change?');
    await ui.shot('terms-debt-remove-confirm');
    await confirm.getByRole('button', { name: 'Remove' }).click();

    await expect.poll(() => calls.some((call) => call.method === 'DELETE')).toBe(true);
    expect(calls.find((call) => call.method === 'DELETE')?.path).toBe(
      '/api/debts/deb-9003/terms/dt-9003-1',
    );
    await expect(page.getByText('Change removed.')).toBeVisible();
    await expect(page.locator('body')).not.toContainText('Changes from January 2027');
    await expect(section.getByRole('listitem')).toHaveCount(1);
    ui.noErrors();
  });

  test('asks from which month only once a dated field has changed', async ({ page, ui }) => {
    const calls = await mockApi(page, { session: 'owner', scheduledTerms: true });
    await serveMortgagePayments(page);
    await page.goto('/debt-plan/deb-9003?tab=terms');
    await page.getByRole('button', { name: 'Edit terms' }).click();
    const dialog = page.getByRole('dialog');

    await dialog.getByLabel('What you call it').fill('Home loan');
    await expect(dialog).not.toContainText('From which month?');

    await dialog.getByLabel('Escrow, each payment').fill('700');
    const month = dialog.getByLabel('From which month?');
    await expect(month).toHaveValue(/^\d{4}-\d{2}$/);
    await month.fill('2027-02');

    await scrollDialogToEnd(page);
    await ui.shot('terms-debt-from-which-month');
    expect(await ui.a11y('the debt dialog, from which month')).toBe(0);
    await ui.noOverflow();

    await dialog.getByRole('button', { name: 'Save' }).click();
    await expect.poll(() => calls.some((call) => call.method === 'PATCH')).toBe(true);
    const patch = calls.find((call) => call.method === 'PATCH')!;
    expect(patch.body).toMatchObject({ escrowPerPayment: '700', effectiveMonth: '2027-02' });
    ui.noErrors();
  });

  test('says the next change on the plan list, small, under the debt', async ({ page, ui }) => {
    await serveMortgageInList(page);
    await page.goto('/debt-plan');

    await expect(page.locator('main')).toContainText('Changes from January 2027');
    await ui.shot('terms-debt-list-changes-from');
    expect(await ui.a11y('the debt plan, a change scheduled')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });
});

test.describe('a debt whose terms change from a month, as a viewer', () => {
  test('reads the history with no Remove and no Edit', async ({ page, ui }) => {
    await mockApi(page, { session: 'viewer', scheduledTerms: true });
    await serveMortgagePayments(page);
    await page.goto('/debt-plan/deb-9003?tab=terms');

    const section = page.getByRole('region', { name: 'Changes over time' });
    await expect(section.getByRole('listitem')).toHaveCount(2);
    await expect(section.getByRole('button')).toHaveCount(0);
    await expect(page.getByRole('button', { name: 'Edit terms' })).toHaveCount(0);

    await ui.shot('terms-debt-viewer');
    expect(await ui.a11y('the debt terms tab, as a viewer')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });
});

test.describe('the history, in the dark theme', () => {
  test.beforeEach(async ({ page }) => {
    await page.addInitScript(() => localStorage.setItem('budget-owl.theme', 'dark'));
    await mockApi(page, { session: 'owner', scheduledTerms: true });
  });

  test('the bill dialog reads correctly in the dark', async ({ page, ui }) => {
    await openBills(page);
    await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');
    await editBill(page, 'Phone');
    await page.getByRole('dialog').getByLabel('Amount', { exact: true }).fill('130');
    await scrollDialogToEnd(page);

    await ui.shot('terms-bill-dialog-dark');
    expect(await ui.a11y('the bill dialog, dark')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('the debt terms tab reads correctly in the dark', async ({ page, ui }) => {
    await serveMortgagePayments(page);
    await page.goto('/debt-plan/deb-9003?tab=terms');
    await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');
    await expect(page.getByRole('region', { name: 'Changes over time' })).toBeVisible();

    await ui.shot('terms-debt-changes-over-time-dark');
    expect(await ui.a11y('the debt terms tab, dark')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });
});
