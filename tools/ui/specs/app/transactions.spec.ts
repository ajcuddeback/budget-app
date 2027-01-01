import { DEMO_TRANSACTIONS } from '../../fixtures/demo-data.js';
import {
  detailPanel,
  editRow,
  ledger,
  ledgerRow,
  openAddSpending,
  openLedger,
  openMoreFields,
  openRow,
  panelRow,
  formDialog,
} from '../../helpers/ledger.js';
import { type ApiCall, mockApi } from '../../helpers/mock-api.js';
import { mockBank } from '../../helpers/mock-bank.js';
import { expect, test } from '../../helpers/ui-test.js';

/**
 * The ledger: `docs/features/transactions.md`, UI section and *Redesign (A)*.
 *
 * Four of these assertions are the feature's rules rather than UI taste, and are here so a later
 * redesign cannot quietly drop them:
 *
 * - **"Needs a category" is a visible state with a filter of its own.** It is the work queue that
 *   turns a pile of transactions into a budget, and the way it gets lost is somebody rendering an
 *   uncategorised row as a blank cell.
 * - **An amount keeps every digit it was given** (ADR-0006). The figure on screen is formatted from
 *   a string, and no screen in this app parses one into a number.
 * - **Nothing is summed on the client** (ADR-0022). The day totals are the server's `dayTotals`,
 *   and a tag's total is the server's too (splits-and-tags.spec.ts); there is no page total.
 * - **A VIEWER is offered nothing to click** but the rows themselves, whose panel holds facts as
 *   text. The server refuses them anyway; the UI's job is not to offer a button that is going to
 *   be refused.
 *
 * The ledger opens on the whole current month, so every test pins the clock to the demo day.
 */

/** The pending grocery row, the one fixture row with no category: today, typed by hand. */
const PENDING_GROCERIES = 'Greenfield Market, minus $92.15, Needs a category, Today';

test.describe('the ledger, as an owner', () => {
  let calls: ApiCall[];
  test.beforeEach(async ({ page }) => {
    calls = await mockApi(page, { session: 'owner' });
  });

  test('lists the month by day, newest first, with the payee, amount and category', async ({
    page,
    ui,
  }) => {
    await openLedger(page);

    await expect(page.getByRole('heading', { name: 'Transactions', level: 1 })).toBeVisible();
    const rows = ledger(page);
    // Newest first: today's grocery shop leads, the first of the month's paycheck ends it.
    const items = rows.getByRole('listitem');
    await expect(items.first().getByRole('button')).toHaveAccessibleName(PENDING_GROCERIES);
    await expect(items.last().getByRole('button')).toHaveAccessibleName(
      /^Northwind Systems, plus \$3,200\.00/,
    );
    // An expense keeps its sign, and income wears a plus.
    await expect(rows.getByText('-$1,450.00')).toBeVisible();
    await expect(rows.getByText('+$3,200.00')).toBeVisible();
    // A child category is composed from parent and name, never pre-joined by the server.
    await expect(rows.getByText('Income → Salary')).toBeVisible();
    await expect(rows.getByText('big shop')).toBeVisible();
    // Days are headings of their own, and today says so.
    await expect(rows.getByRole('heading', { name: /^Today/ })).toBeVisible();
    // Nothing is totalled on the client: the old page total is gone, not moved.
    await expect(page.getByText('This page adds up to')).toHaveCount(0);

    await ui.shot('transactions-ledger');
    expect(await ui.a11y('ledger, populated')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('opens on the whole current month, first day to last', async ({ page }) => {
    const first = page.waitForRequest((request) => {
      const url = new URL(request.url());
      return url.pathname === '/api/transactions' && url.searchParams.get('uncategorised') === null;
    });
    await openLedger(page);

    const url = new URL((await first).url());
    expect(url.searchParams.get('from')).toBe('2026-08-01');
    expect(url.searchParams.get('to')).toBe('2026-08-31');
    await expect(page.locator('#filter-month')).toHaveValue('2026-08');
  });

  test('says a transaction needs a category rather than leaving the space blank', async ({
    page,
    ui,
  }) => {
    await openLedger(page);

    await expect(ledgerRow(page, PENDING_GROCERIES)).toBeVisible();
    await expect(ledgerRow(page, PENDING_GROCERIES).getByText('Needs a category')).toBeVisible();

    await ui.shot('transactions-needs-category');
    ui.noErrors();
  });

  test('filters down to only the transactions that need a category, whatever their date', async ({
    page,
    ui,
  }) => {
    await openLedger(page);

    const chip = page.getByRole('button', { name: 'Needs a category · 1' });
    await expect(chip).toHaveAttribute('aria-pressed', 'false');
    const queue = page.waitForRequest((request) => {
      const url = new URL(request.url());
      return (
        url.pathname === '/api/transactions' && url.searchParams.get('uncategorised') === 'true'
      );
    });
    await chip.click();

    // The queue is every row with no category, so it drops the month.
    const sent = new URL((await queue).url());
    expect(sent.searchParams.get('from')).toBeNull();
    expect(sent.searchParams.get('to')).toBeNull();
    await expect(chip).toHaveAttribute('aria-pressed', 'true');
    // One fixture row has no category. The two transfer legs also have none, and are deliberately
    // NOT here: a transfer is neither income nor spending, so no category could be right for it.
    const rows = ledger(page);
    await expect(rows.getByRole('listitem')).toHaveCount(1);
    await expect(rows.getByText('Northwind Systems')).toHaveCount(0);
    await expect(rows.getByText(/^Moved to/)).toHaveCount(0);

    await ui.shot('transactions-work-queue');
    expect(await ui.a11y('ledger, uncategorised only')).toBe(0);
    ui.noErrors();
  });

  test('narrows the ledger to one account and drops the account from each row', async ({
    page,
    ui,
  }) => {
    await openLedger(page);

    await page.getByLabel('Account').first().selectOption({ label: 'Travel Card' });

    const rows = ledger(page);
    await expect(rows.getByRole('listitem')).toHaveCount(2);
    await expect(rows.getByText('City Transit')).toBeVisible();
    // With one account in view its name on every row is noise.
    await expect(rows.getByText('Travel Card')).toHaveCount(0);
    await expect(rows.getByText('Everyday Checking')).toHaveCount(0);

    await ui.shot('transactions-one-account');
    ui.noErrors();
  });

  test('finds a transaction by its note or its payee', async ({ page }) => {
    await openLedger(page);

    await page.getByLabel('Search').fill('big shop');
    await page.getByLabel('Search').blur();

    const rows = ledger(page);
    await expect(rows.getByRole('listitem')).toHaveCount(1);
    await expect(rows.getByText('big shop')).toBeVisible();
  });

  test('says nothing matches, rather than looking empty, when a filter excludes everything', async ({
    page,
    ui,
  }) => {
    await openLedger(page);

    await page.getByLabel('Search').fill('nothing is called this');
    await page.getByLabel('Search').blur();

    await expect(page.getByText('Nothing matches these filters.')).toBeVisible();
    const clear = ledger(page).getByRole('button', { name: 'Clear filters' });
    await expect(clear).toBeVisible();

    await ui.shot('transactions-no-matches');
    expect(await ui.a11y('ledger, no matches')).toBe(0);

    await clear.click();
    await expect(ledgerRow(page, PENDING_GROCERIES)).toBeVisible();
    ui.noErrors();
  });

  test('says where the month ends, and Show July adds the month before to it', async ({
    page,
    ui,
  }) => {
    await openLedger(page);

    await expect(page.getByText("That's everything since Aug 1, 2026.")).toBeVisible();
    const earlier = page.waitForRequest((request) => {
      const url = new URL(request.url());
      return url.pathname === '/api/transactions' && url.searchParams.get('from') === '2026-07-01';
    });
    await page.getByRole('button', { name: 'Show July' }).click();

    expect(new URL((await earlier).url()).searchParams.get('to')).toBe('2026-08-31');
    // August's rows are still there: the month before is added, not swapped in.
    await expect(ledgerRow(page, PENDING_GROCERIES)).toBeVisible();

    await ui.shot('transactions-month-end');
    ui.noErrors();
  });

  test('Show more reads the next page and adds it under the days already shown', async ({
    page,
    ui,
  }) => {
    // Two pages of five: the first holds the newest rows, the second the rest.
    await page.route(/\/api\/transactions\?/, (route) => {
      const url = new URL(route.request().url());
      if (url.searchParams.get('uncategorised') === 'true') {
        return route.fallback();
      }
      const index = Number(url.searchParams.get('page'));
      const content = index === 0 ? DEMO_TRANSACTIONS.slice(0, 5) : DEMO_TRANSACTIONS.slice(5);
      return route.fulfill({
        json: { content, page: index, size: 5, totalElements: 10, totalPages: 2 },
      });
    });
    await openLedger(page);

    const rows = ledger(page);
    await expect(ledgerRow(page, PENDING_GROCERIES)).toBeVisible();
    await expect(rows.getByText('City Transit')).toHaveCount(0);
    // There is no pager and no page number: only Show more.
    await expect(page.getByRole('button', { name: 'Next', exact: true })).toHaveCount(0);
    const next = page.waitForRequest((request) => {
      const url = new URL(request.url());
      return url.pathname === '/api/transactions' && url.searchParams.get('page') === '1';
    });
    await page.getByRole('button', { name: 'Show more' }).click();

    const sent = new URL((await next).url());
    expect(sent.searchParams.get('from')).toBe('2026-08-01');
    await expect(rows.getByText('City Transit')).toBeVisible();
    await expect(rows.getByText('Northwind Systems')).toBeVisible();
    // The first page stays, above.
    await expect(ledgerRow(page, PENDING_GROCERIES)).toBeVisible();
    await expect(page.getByRole('button', { name: 'Show more' })).toHaveCount(0);

    await ui.shot('transactions-show-more');
    ui.noErrors();
  });

  test('a row opens its detail panel, and Close or Escape puts focus back on the row', async ({
    page,
    ui,
  }) => {
    await openLedger(page);

    const panel = await openRow(page, PENDING_GROCERIES);
    await expect(panel.getByRole('heading', { name: 'Greenfield Market' })).toBeVisible();
    await expect(panel.getByText('-$92.15')).toBeVisible();
    await expect(panel.getByText('Typed by hand.')).toBeVisible();
    // Edit and Delete in plain sight, in the box under the header, as on a transfer.
    await expect(panel.getByRole('button', { name: 'Edit', exact: true })).toBeVisible();
    await expect(panel.getByRole('button', { name: 'Delete', exact: true })).toBeVisible();
    // Greenfield Market was filed under Groceries before: one tap, then Other… for the rest.
    const whatWasIt = panel.getByRole('group', { name: 'What was it?' });
    await expect(whatWasIt).toContainText('Needs a category');
    await expect(whatWasIt.getByRole('button')).toHaveText(['Groceries', 'Other…']);
    await expect(panelRow(panel, 'Put in an envelope')).toBeVisible();
    await expect(panelRow(panel, 'Match to a bill or debt')).toBeVisible();
    await expect(panelRow(panel, 'Split, tags or a note')).toBeVisible();
    await expect(panel.getByRole('button', { name: 'This is a transfer…' })).toBeVisible();

    await ui.shot('transactions-detail-panel');
    expect(await ui.a11y('ledger with the detail panel open')).toBe(0);
    await ui.noOverflow();

    await panel.getByRole('button', { name: 'Close', exact: true }).click();
    await expect(detailPanel(page)).toHaveCount(0);
    await expect(ledgerRow(page, PENDING_GROCERIES)).toBeFocused();

    await openRow(page, PENDING_GROCERIES);
    await page.keyboard.press('Escape');
    await expect(detailPanel(page)).toHaveCount(0);
    await expect(ledgerRow(page, PENDING_GROCERIES)).toBeFocused();
    ui.noErrors();
  });

  test('Mark cleared, in the panel of a pending row, sends only the status', async ({
    page,
    ui,
  }) => {
    await openLedger(page);

    const panel = await openRow(page, PENDING_GROCERIES);
    await expect(panel.getByText('Pending', { exact: true })).toBeVisible();
    await panel.getByRole('button', { name: 'Mark cleared' }).click();

    await expect(page.getByRole('status').filter({ hasText: 'Marked as cleared.' })).toBeVisible();
    const patch = calls.find(
      (call) => call.method === 'PATCH' && call.path === '/api/transactions/txn-0010',
    );
    expect(patch?.body).toEqual({ version: 0, status: 'CLEARED' });
    ui.noErrors();
  });

  test('What was it? opens the form on the row, and a category is saved with it', async ({
    page,
    ui,
  }) => {
    await openLedger(page);

    const panel = await openRow(page, PENDING_GROCERIES);
    await panelRow(panel, 'What was it?').click();
    const dialog = formDialog(page);
    await expect(dialog.getByRole('heading', { name: 'Edit transaction' })).toBeVisible();
    // Edit shows its fields directly, not behind Add spending's disclosure.
    await expect(dialog.getByLabel('Category')).toBeVisible();
    await expect(dialog.getByLabel('Category')).toHaveValue('');
    await dialog.getByLabel('Category').selectOption({ label: 'Groceries' });

    await ui.shot('transactions-categorise');
    expect(await ui.a11y('edit form, from What was it?')).toBe(0);
    await dialog.getByRole('button', { name: 'Save', exact: true }).click();

    await expect(formDialog(page)).toHaveCount(0);
    await expect(page.getByRole('status').filter({ hasText: 'Transaction saved.' })).toBeVisible();
    const patch = calls.find(
      (call) => call.method === 'PATCH' && call.path === '/api/transactions/txn-0010',
    );
    expect(patch?.body).toMatchObject({ categoryId: 'cat-0006' });
    ui.noErrors();
  });

  test('adds spending without asking anyone to type a minus sign', async ({ page, ui }) => {
    await openLedger(page);

    const dialog = await openAddSpending(page);
    // The direction is a choice, and "Money out" is the common case so it is already selected.
    await expect(dialog.getByLabel('Money out')).toBeChecked();
    // The money comes first; everything else waits in the disclosure.
    await expect(dialog.getByLabel('Category')).toBeHidden();

    await dialog.getByLabel('How much?').fill('18.40');
    await dialog.getByLabel('Where?').fill('Greenfield Market');
    await openMoreFields(dialog);
    // A category is optional, and the option that says so comes first.
    await expect(dialog.getByLabel('Category')).toHaveValue('');
    await dialog.getByLabel('Category').selectOption({ label: 'Groceries' });

    await ui.shot('transactions-entry-form');
    expect(await ui.a11y('transaction entry form')).toBe(0);

    await dialog.getByRole('button', { name: 'Save', exact: true }).click();
    await expect(formDialog(page)).toHaveCount(0);
    await expect(
      page.getByRole('status').filter({ hasText: 'Transaction recorded' }),
    ).toBeVisible();
    const created = calls.find(
      (call) => call.method === 'POST' && call.path === '/api/transactions',
    );
    // The sign comes from "Money out", and the digits are the ones typed (ADR-0006).
    expect(created?.body).toMatchObject({
      amount: '-18.40',
      payeeName: 'Greenfield Market',
      categoryId: 'cat-0006',
      date: '2026-08-20',
    });

    ui.noErrors();
  });

  test('asks the money first, in order, and names the fields for the direction', async ({
    page,
  }) => {
    await openLedger(page);
    const dialog = await openAddSpending(page);

    await expect(dialog.getByLabel('How much?')).toBeVisible();
    await expect(dialog.getByLabel('Where?')).toBeVisible();
    await expect(dialog.getByLabel('Paid with')).toBeVisible();
    await expect(dialog.getByLabel('When')).toHaveValue('2026-08-20');
    // An envelope of the month is offered as chips, with "None" chosen until one is picked.
    const envelopes = dialog.getByRole('group', { name: 'Which envelope?' });
    await expect(envelopes.getByRole('radio', { name: 'None' })).toBeChecked();
    await expect(envelopes.getByRole('radio', { name: /^Groceries · .+ left$/ })).toBeVisible();

    await dialog.getByLabel('Money in').check();
    await expect(dialog.getByLabel('From?')).toBeVisible();
    await expect(dialog.getByLabel('Into')).toBeVisible();
    await expect(dialog.getByRole('group', { name: 'Which envelope?' })).toHaveCount(0);
  });

  test('suggests payees the household has used before', async ({ page, ui }) => {
    await openLedger(page);
    const dialog = await openAddSpending(page);

    await dialog.getByLabel('Where?').fill('Green');

    // A native datalist, so the options exist in the DOM rather than in a hand-built popup.
    await expect(page.locator('#transaction-payee-suggestions option')).toHaveCount(1);

    await ui.shot('transactions-payee-suggestions');
    ui.noErrors();
  });

  test('says where a transaction goes before deleting it, from the edit form', async ({
    page,
    ui,
  }) => {
    await openLedger(page);

    const dialog = await editRow(page, PENDING_GROCERIES);
    await dialog.getByRole('button', { name: 'Delete', exact: true }).click();

    const confirm = page.getByRole('dialog', { name: 'Delete this transaction?' });
    await expect(confirm.getByText(/account balance goes back/)).toBeVisible();
    expect(calls.some((call) => call.method === 'DELETE')).toBe(false);

    await ui.shot('transactions-delete-confirm');
    expect(await ui.a11y('delete confirmation')).toBe(0);

    await confirm.getByRole('button', { name: 'Delete', exact: true }).click();
    await expect(
      page.getByRole('status').filter({ hasText: 'Transaction deleted.' }),
    ).toBeVisible();
    expect(
      calls.some((call) => call.method === 'DELETE' && call.path === '/api/transactions/txn-0010'),
    ).toBe(true);
    await expect(detailPanel(page)).toHaveCount(0);
    ui.noErrors();
  });

  test("the panel's own Edit opens the form, and its Delete asks first and deletes", async ({
    page,
    ui,
  }) => {
    await openLedger(page);

    await (
      await openRow(page, PENDING_GROCERIES)
    )
      .getByRole('button', { name: 'Edit', exact: true })
      .click();
    const dialog = formDialog(page);
    await expect(dialog.getByRole('heading', { name: 'Edit transaction' })).toBeVisible();
    await dialog.getByRole('button', { name: 'Cancel', exact: true }).click();
    await expect(dialog).toHaveCount(0);

    // The panel stays open on the row behind the form.
    const panel = detailPanel(page);
    await panel.getByRole('button', { name: 'Delete', exact: true }).click();
    const confirm = page.getByRole('dialog', { name: 'Delete this transaction?' });
    await expect(confirm.getByText(/account balance goes back/)).toBeVisible();
    expect(calls.some((call) => call.method === 'DELETE')).toBe(false);

    await confirm.getByRole('button', { name: 'Delete', exact: true }).click();
    await expect(
      page.getByRole('status').filter({ hasText: 'Transaction deleted.' }),
    ).toBeVisible();
    expect(
      calls.some((call) => call.method === 'DELETE' && call.path === '/api/transactions/txn-0010'),
    ).toBe(true);
    ui.noErrors();
  });

  test("a day header says the server's total for the day", async ({ page, ui }) => {
    await openLedger(page);

    // Today has the one grocery row; the total is the server's figure, not the rows added here.
    const today = ledger(page).getByRole('region', { name: /^Today/ });
    await expect(today.locator('.day-total')).toHaveText(/Total for the day\s*-\$92\.15/);
    ui.noErrors();
  });

  test('From your bank and Typed by hand ask for source, one at a time, and clear', async ({
    page,
    ui,
  }) => {
    await openLedger(page);
    const filters = page.getByRole('form', { name: 'Narrow the list' });
    const bank = filters.getByRole('button', { name: 'From your bank' });
    const hand = filters.getByRole('button', { name: 'Typed by hand' });

    await hand.click();
    await expect(hand).toHaveAttribute('aria-pressed', 'true');
    await expect(ledgerRow(page, PENDING_GROCERIES)).toBeVisible();
    expect(
      calls.some((call) => call.path === '/api/transactions' && call.query?.['source'] === 'HAND'),
    ).toBe(true);
    await ui.shot('transactions-filter-by-hand');

    await bank.click();
    await expect(bank).toHaveAttribute('aria-pressed', 'true');
    await expect(hand).toHaveAttribute('aria-pressed', 'false');
    // No fixture row came from a bank: the filter says so rather than looking empty.
    await expect(page.getByText('Nothing matches these filters.')).toBeVisible();

    await page.getByRole('button', { name: 'Clear filters' }).first().click();
    await expect(bank).toHaveAttribute('aria-pressed', 'false');
    await expect(ledgerRow(page, PENDING_GROCERIES)).toBeVisible();
    ui.noErrors();
  });

  test("What was it? files the row under the payee's earlier category in one tap", async ({
    page,
    ui,
  }) => {
    await openLedger(page);

    const panel = await openRow(page, PENDING_GROCERIES);
    await panel
      .getByRole('group', { name: 'What was it?' })
      .getByRole('button', { name: 'Groceries' })
      .click();

    await expect(page.getByRole('status').filter({ hasText: 'Transaction saved.' })).toBeVisible();
    const history = calls.find(
      (call) => call.path === '/api/transactions' && call.query?.['payeeId'] === 'pay-0003',
    );
    expect(history).toBeDefined();
    const patch = calls.find(
      (call) => call.method === 'PATCH' && call.path === '/api/transactions/txn-0010',
    );
    // The edit form's own write when only the category changes: nothing else is sent.
    expect(patch?.body).toEqual({ version: 0, categoryId: 'cat-0006' });
    ui.noErrors();
  });

  test('renders on a phone without anything running off the side', async ({ page, ui }) => {
    await page.setViewportSize({ width: 390, height: 844 });
    await openLedger(page);

    await expect(ledgerRow(page, PENDING_GROCERIES)).toBeVisible();

    await ui.shot('transactions-ledger-phone');
    await ui.noOverflow();
    expect(await ui.a11y('ledger on a phone')).toBe(0);

    // Below 64rem the panel is a sheet from the bottom; it still holds every row.
    const panel = await openRow(page, PENDING_GROCERIES);
    await expect(panelRow(panel, 'What was it?')).toBeVisible();
    await expect(panel.getByRole('button', { name: 'Delete', exact: true })).toBeVisible();
    await ui.shot('transactions-detail-sheet-phone');
    await ui.noOverflow();
    expect(await ui.a11y('detail sheet on a phone')).toBe(0);
    ui.noErrors();
  });
});

test.describe('the ledger, in the dark theme', () => {
  test.beforeEach(async ({ page }) => {
    await mockApi(page, { session: 'owner' });
    await page.addInitScript(() => localStorage.setItem('budget-owl.theme', 'dark'));
  });

  test('the rows, the amounts and the needs-a-category marks stay legible', async ({
    page,
    ui,
  }) => {
    await openLedger(page);
    await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');
    await expect(ledgerRow(page, PENDING_GROCERIES)).toBeVisible();

    await ui.shot('transactions-ledger-dark');
    expect(await ui.a11y('ledger in dark')).toBe(0);
    await ui.noOverflow();

    await openRow(page, PENDING_GROCERIES);
    await ui.shot('transactions-detail-panel-dark');
    expect(await ui.a11y('detail panel in dark')).toBe(0);
    ui.noErrors();
  });
});

test.describe('the ledger, as a viewer', () => {
  test.beforeEach(async ({ page }) => {
    await mockApi(page, { session: 'viewer' });
  });

  test('offers a viewer nothing to click but the rows, and their panel only reads', async ({
    page,
    ui,
  }) => {
    await openLedger(page);

    await expect(ledgerRow(page, PENDING_GROCERIES)).toBeVisible();
    await expect(page.getByRole('button', { name: 'Add spending' })).toHaveCount(0);
    await expect(page.getByRole('button', { name: 'Move money' })).toHaveCount(0);
    await expect(page.getByRole('link', { name: 'Import a file' })).toHaveCount(0);

    const panel = await openRow(page, PENDING_GROCERIES);
    // The facts are there, as text.
    await expect(panel.getByText('What was it?')).toBeVisible();
    await expect(panel.getByText('Needs a category')).toBeVisible();
    // The one control is Close.
    await expect(panel.getByRole('button')).toHaveCount(1);
    await expect(panel.getByRole('button', { name: 'Close', exact: true })).toBeVisible();
    await expect(page.getByRole('button', { name: 'Mark cleared' })).toHaveCount(0);
    await expect(page.getByRole('button', { name: 'Delete' })).toHaveCount(0);
    await expect(page.getByRole('button', { name: 'Edit' })).toHaveCount(0);

    await ui.shot('transactions-viewer');
    expect(await ui.a11y('ledger as a viewer')).toBe(0);
    ui.noErrors();
  });
});

/**
 * 0.9.1, owner requests 4 and 5: the header says when the banks were last synced, a synced row
 * names the bank it came from, and a waiting card payment says what it waits for.
 */
test.describe('the ledger with bank sync', () => {
  test('says when the banks were last synced, and nothing without bank sync', async ({
    page,
    ui,
  }) => {
    await mockApi(page, { session: 'owner', balanceCorrection: 'demo' });
    await mockBank(page, {});
    await openLedger(page);

    const line = page.getByTestId('sync-line');
    await expect(line).toHaveText(/^\s*Synced today at .+ · Your bank\s*$/);
    await expect(line.getByRole('link')).toHaveCount(0);
    // The synced row names its bank and the last check, in the reader's own time.
    const panel = await openRow(page, 'Greenfield Market, minus $92.15');
    await expect(panel.getByText(/^Synced from your bank · checked today at /)).toBeVisible();
    await expect(panel.getByText('From your bank.')).toHaveCount(0);
    await ui.shot('transactions-sync-line');
    expect(await ui.a11y('ledger, sync line')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('says which bank is behind, with the way to Bank connections', async ({ page, ui }) => {
    await mockApi(page, { session: 'owner', balanceCorrection: 'demo' });
    await mockBank(page, { bankStatus184: true });
    await openLedger(page);

    const line = page.getByTestId('sync-line');
    await expect(line).toContainText(
      "Harbor Credit Union hasn't sent anything new since Aug 18, 2026.",
    );
    await expect(line.getByRole('link', { name: 'See Bank connections' })).toHaveAttribute(
      'href',
      '/bank-connections',
    );
    await ui.shot('transactions-sync-line-stale');
    expect(await ui.a11y('ledger, stale sync line')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('a household with no bank sync sees no sync line', async ({ page }) => {
    await mockApi(page, { session: 'owner' });
    await openLedger(page);
    await expect(page.getByRole('heading', { name: 'Transactions', level: 1 })).toBeVisible();
    await expect(page.getByTestId('sync-line')).toHaveCount(0);
  });
});
