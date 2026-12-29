import type { Locator, Page } from '@playwright/test';
import { CHECK_IN_API } from '../../fixtures/check-in-api.generated.js';
import {
  editRow,
  openAddSpending,
  openLedger,
  openMoreFields,
  formDialog,
} from '../../helpers/ledger.js';
import { mockApi } from '../../helpers/mock-api.js';
import { expect, test } from '../../helpers/ui-test.js';

/**
 * Linking at save, and Mark paid that always records or links (#115):
 * `docs/features/transactions.md`, `bills-and-income.md`, `weekly-check-in.md`.
 *
 * The rules these assertions hold in place:
 *
 * - **"Pays a bill" is on the form, optional, and empty unless the server suggests one** by a
 *   charge rule or the payee's name, never by amount alone. On Add spending a suggestion is one
 *   line, "Pays the … bill · Suggested", with Change; Change opens the field, which says why under
 *   it. The person's own choice, "Not linked" too, is never changed for them.
 * - **Mark paid and Received offer a transaction already recorded first** when the server points
 *   at one, so a payment typed in or imported is not recorded twice.
 * - **A bill and an envelope rule each other out**, and a link is sent on the save, with no amount
 *   of its own.
 * - **"Already recorded?" is advisory.** It lists the matches and lets the person save anyway.
 * - **Mark paid is never a bare tick**: an account, or a transaction already recorded.
 * - **An older server loses the new fields, not the form.**
 */

async function openForm(page: Page): Promise<ReturnType<Page['getByRole']>> {
  await openLedger(page);
  return openAddSpending(page);
}

async function fillSpend(dialog: ReturnType<Page['getByRole']>, amount: string, payee: string) {
  await dialog.getByLabel('How much?').fill(amount);
  await dialog.getByLabel('Where?').fill(payee);
}

/** Change, on the suggested line: the bill field opens in the disclosure, with the suggestion. */
async function changeSuggestion(dialog: ReturnType<Page['getByRole']>): Promise<void> {
  await dialog.getByRole('button', { name: 'Change', exact: true }).click();
}

for (const theme of ['light', 'dark'] as const) {
  test.describe(`"Pays a bill" on the form, ${theme} theme`, () => {
    test.beforeEach(async ({ page }) => {
      await page.addInitScript((value) => localStorage.setItem('budget-owl.theme', value), theme);
    });

    test('pre-fills the bill the payee’s name matches, says why, and sends no amount', async ({
      page,
      ui,
    }) => {
      const calls = await mockApi(page, { session: 'owner' });
      const dialog = await openForm(page);
      await expect(page.locator('html')).toHaveAttribute('data-theme', theme);
      await fillSpend(dialog, '186.00', 'Council tax');

      // The suggestion is one line until the person asks to change it.
      await expect(dialog.getByText('Pays the Council tax bill · Suggested')).toBeVisible();
      await expect(dialog.getByLabel('Pays a bill')).toHaveCount(0);
      await ui.shot(`transaction-form-suggested-line-${theme}`);
      await changeSuggestion(dialog);
      const field = dialog.getByLabel('Pays a bill');
      await expect(field).toBeVisible();
      await expect(field).toHaveValue('bill|bil-0004|2026-08-10');
      await expect(dialog.getByText('Suggested: the name matches')).toBeVisible();
      await dialog.getByLabel(/Remember: Council tax charges of about/).check();
      await ui.shot(`transaction-form-prefilled-${theme}`);
      expect(await ui.a11y(`transaction form, pre-filled, ${theme}`)).toBe(0);
      await ui.noOverflow();

      await dialog.getByRole('button', { name: 'Save', exact: true }).click();
      await expect(page.getByRole('dialog')).toHaveCount(0);
      await expect(
        page.getByRole('status').filter({ hasText: 'recorded and linked' }),
      ).toBeVisible();
      const created = calls.find(
        (call) => call.method === 'POST' && call.path === '/api/transactions',
      );
      expect(created?.body).toMatchObject({
        amount: '-186.00',
        planLink: { billId: 'bil-0004', dueDate: '2026-08-10', rememberRule: true },
      });
      expect(created?.body).not.toHaveProperty('envelopeId');
      ui.noErrors();
    });

    test('keeps “Not linked” once the person chooses it, whatever is typed next', async ({
      page,
      ui,
    }) => {
      const calls = await mockApi(page, { session: 'owner' });
      const dialog = await openForm(page);
      await fillSpend(dialog, '186.00', 'Council tax');
      await changeSuggestion(dialog);
      const field = dialog.getByLabel('Pays a bill');
      await expect(field).not.toHaveValue('');
      await field.selectOption({ label: 'Not linked' });

      // The list is read again for the new payee, which the server suggests Council tax for too.
      const reread = page.waitForResponse(
        (response) =>
          response.url().includes('/api/plan-candidates') && response.url().includes('County'),
      );
      await dialog.getByLabel('Where?').fill('County Council');
      await reread;
      await expect(field).toHaveValue('');
      await expect(dialog.getByText(/^Suggested:/)).toHaveCount(0);
      await expect(dialog.getByText(/ · Suggested/)).toHaveCount(0);
      await ui.shot(`transaction-form-not-linked-kept-${theme}`);
      await dialog.getByRole('button', { name: 'Save', exact: true }).click();
      await expect(page.getByRole('dialog')).toHaveCount(0);
      const created = calls.find(
        (call) => call.method === 'POST' && call.path === '/api/transactions',
      );
      expect(created?.body).not.toHaveProperty('planLink');
      ui.noErrors();
    });

    test('shows the list without a suggestion, and nothing extra for it', async ({ page, ui }) => {
      await mockApi(page, { session: 'owner' });
      const dialog = await openForm(page);
      await fillSpend(dialog, '12.00', 'Corner Shop');

      // No suggestion, so no suggested line: the field waits in the disclosure, empty.
      await expect(dialog.getByText(/ · Suggested/)).toHaveCount(0);
      await openMoreFields(dialog);
      const field = dialog.getByLabel('Pays a bill');
      await expect(field).toBeVisible();
      await expect(field).toHaveValue('');
      await expect(
        dialog.getByText('Optional. Marks that bill paid with this payment.'),
      ).toBeVisible();
      await expect(dialog.getByText(/^Suggested:/)).toHaveCount(0);
      await ui.shot(`transaction-form-no-suggestion-${theme}`);
      expect(await ui.a11y(`transaction form, no suggestion, ${theme}`)).toBe(0);
      ui.noErrors();
    });

    test('asks the debt question for a bill that pays a debt, and sends the choice', async ({
      page,
      ui,
    }) => {
      const calls = await mockApi(page, { session: 'owner' });
      const dialog = await openForm(page);
      await fillSpend(dialog, '342.00', 'Ally Auto');

      await expect(dialog.getByText('Pays the Car payment bill · Suggested')).toBeVisible();
      await changeSuggestion(dialog);
      await expect(dialog.getByLabel('Pays a bill')).toHaveValue('bill|bil-0008|2026-08-05');
      await expect(dialog.getByText('Suggested: you linked this payee before')).toBeVisible();
      const record = dialog.getByLabel('Also record this against Car loan');
      // Ticked from the start, as everywhere a bill is marked paid (ADR-0086, 0.8.2).
      await expect(record).toBeChecked();
      await ui.shot(`transaction-form-debt-${theme}`);
      await dialog.getByRole('button', { name: 'Save', exact: true }).click();

      await expect(page.getByRole('dialog')).toHaveCount(0);
      const created = calls.find(
        (call) => call.method === 'POST' && call.path === '/api/transactions',
      );
      expect(created?.body).toMatchObject({
        planLink: { billId: 'bil-0008', dueDate: '2026-08-05', recordDebtPayment: true },
      });
      ui.noErrors();
    });

    test('offers "Paycheck" for money in', async ({ page, ui }) => {
      const calls = await mockApi(page, { session: 'owner' });
      const dialog = await openForm(page);
      await dialog.getByLabel('Money in').check();
      await dialog.getByLabel('How much?').fill('3200.00');
      await dialog.getByLabel('From?').fill('Northwind Systems');

      await expect(dialog.getByText('Salary paycheck · Suggested')).toBeVisible();
      await changeSuggestion(dialog);
      await expect(dialog.getByLabel('Paycheck')).toHaveValue('income|inc-0001|2026-08-28');
      await expect(dialog.getByText('Suggested: the name matches')).toBeVisible();
      await ui.shot(`transaction-form-paycheck-${theme}`);
      await dialog.getByRole('button', { name: 'Save', exact: true }).click();

      await expect(page.getByRole('dialog')).toHaveCount(0);
      const created = calls.find(
        (call) => call.method === 'POST' && call.path === '/api/transactions',
      );
      expect(created?.body).toMatchObject({
        planLink: { incomeSourceId: 'inc-0001', payDate: '2026-08-28' },
      });
      ui.noErrors();
    });

    test('stays, disabled, and says so when no bill is due within a week', async ({ page, ui }) => {
      await mockApi(page, { session: 'owner' });
      await page.route('**/api/plan-candidates?*', (route) =>
        route.fulfill({
          json: {
            transactionId: null,
            kind: 'NONE',
            reason: null,
            currency: 'USD',
            bills: [],
            income: [],
            truncated: false,
          },
        }),
      );
      const dialog = await openForm(page);
      await fillSpend(dialog, '12.00', 'Corner Shop');
      await openMoreFields(dialog);

      const field = dialog.getByLabel('Pays a bill');
      await expect(field).toBeVisible();
      await expect(field).toBeDisabled();
      await expect(field.locator('option').first()).toHaveText(
        'No bills due within a week of this date',
      );
      await expect(
        dialog.getByText('You can also link it later from the transaction.'),
      ).toBeVisible();
      await ui.shot(`transaction-form-no-bills-near-${theme}`);
      expect(await ui.a11y(`transaction form, no bills near, ${theme}`)).toBe(0);
      await ui.noOverflow();
      ui.noErrors();
    });

    test('adds the link to an edit', async ({ page, ui }) => {
      const calls = await mockApi(page, { session: 'owner' });
      await openLedger(page);
      const dialog = await editRow(page, 'Greenfield Market, minus $92.15');

      // Edit shows the field directly: there is no disclosure on an edit.
      const field = dialog.getByLabel('Pays a bill');
      await expect(field).toBeVisible();
      // The list is the server's, in its order: Council tax, Cleaner, Car payment.
      await field.selectOption({ index: 2 });
      await ui.shot(`transaction-form-edit-${theme}`);
      expect(await ui.a11y(`transaction form, edit, ${theme}`)).toBe(0);
      await dialog.getByRole('button', { name: 'Save', exact: true }).click();

      await expect(formDialog(page)).toHaveCount(0);
      const patch = calls.find(
        (call) => call.method === 'PATCH' && call.path.startsWith('/api/transactions/'),
      );
      expect(patch?.path).toBe('/api/transactions/txn-0010');
      expect(patch?.body).toMatchObject({ planLink: { billId: 'bil-0002' } });
      ui.noErrors();
    });

    test('keeps the form filled and says why when the server refuses the link', async ({
      page,
      ui,
    }) => {
      await mockApi(page, { session: 'owner' });
      await page.route('**/api/transactions', (route) =>
        route.request().method() === 'POST'
          ? route.fulfill({
              status: 409,
              contentType: 'application/problem+json',
              body: JSON.stringify({
                status: 409,
                code: 'transaction-already-planned',
                title: 'Already planned',
              }),
            })
          : route.fallback(),
      );
      const dialog = await openForm(page);
      await fillSpend(dialog, '186.00', 'Council tax');
      await expect(dialog.getByText('Pays the Council tax bill · Suggested')).toBeVisible();
      await dialog.getByRole('button', { name: 'Save', exact: true }).click();

      await expect(dialog.getByRole('alert')).toContainText('already counts this transaction');
      await expect(dialog.getByLabel('How much?')).toHaveValue('186.00');
      await expect(dialog.getByText('Pays the Council tax bill · Suggested')).toBeVisible();
      await ui.shot(`transaction-form-refused-${theme}`);
      expect(await ui.a11y(`transaction form, refused, ${theme}`)).toBe(0);
      ui.noErrors();
    });

    test('asks "Already recorded?" and lets the person save anyway', async ({ page, ui }) => {
      const calls = await mockApi(page, { session: 'owner' });
      const dialog = await openForm(page);
      await fillSpend(dialog, '92.15', 'Greenfield Market');
      await dialog.getByRole('button', { name: 'Save', exact: true }).click();

      const warning = page.getByRole('dialog', { name: 'Already recorded?' });
      await expect(warning).toBeVisible();
      await expect(warning).toContainText('Greenfield Market');
      await expect(warning).toContainText('$92.15');
      await ui.shot(`transaction-already-recorded-${theme}`);
      expect(await ui.a11y(`already recorded, ${theme}`)).toBe(0);
      await ui.noOverflow();
      expect(
        calls.some((call) => call.method === 'POST' && call.path === '/api/transactions'),
      ).toBe(false);

      await warning.getByRole('button', { name: 'Cancel' }).click();
      // The warning sits inside the form's dialog: wait for it to close before the next Save, or
      // "Save" also matches its "Save anyway" while it is still on its way out.
      await expect(warning).toBeHidden();
      await expect(dialog.getByLabel('How much?')).toHaveValue('92.15');
      await dialog.getByRole('button', { name: 'Save', exact: true }).click();
      await page
        .getByRole('dialog', { name: 'Already recorded?' })
        .getByRole('button', { name: 'Save anyway' })
        .click();

      await expect(page.getByRole('dialog')).toHaveCount(0);
      expect(
        calls.some((call) => call.method === 'POST' && call.path === '/api/transactions'),
      ).toBe(true);
      ui.noErrors();
    });
  });
}

test.describe('an older server, on the transaction form', () => {
  test('has no "Pays a bill" and no "Already recorded?", and still saves', async ({ page, ui }) => {
    const calls = await mockApi(page, { session: 'owner', planForm: 'unsupported' });
    const dialog = await openForm(page);
    await fillSpend(dialog, '92.15', 'Greenfield Market');
    await openMoreFields(dialog);

    await expect(dialog.getByLabel('Note')).toBeVisible();
    await expect(dialog.getByLabel('Pays a bill')).toHaveCount(0);
    await ui.shot('transaction-form-older-server');
    await dialog.getByRole('button', { name: 'Save', exact: true }).click();

    await expect(page.getByRole('dialog')).toHaveCount(0);
    expect(calls.some((call) => call.method === 'POST' && call.path === '/api/transactions')).toBe(
      true,
    );
    ui.noErrors();
  });
});

for (const theme of ['light', 'dark'] as const) {
  test.describe(`Mark paid on Budget, ${theme} theme`, () => {
    test.beforeEach(async ({ page }) => {
      await page.addInitScript((value) => localStorage.setItem('budget-owl.theme', value), theme);
    });

    /** The first Cleaner row still to pay (Redesign A: one row per Friday, Mark paid on it). */
    const cleanerRow = (page: Page) =>
      page
        .getByRole('region', { name: 'Your bills' })
        .getByRole('listitem')
        .filter({ has: page.getByText('Cleaner', { exact: true }) })
        .filter({ has: page.getByRole('button', { name: /Mark paid/ }) })
        .first();

    /** Opens a row's More, where the corrections are (Redesign A; it was "Correct this"). */
    const openMore = (row: Locator, name: string) =>
      row.locator('summary').filter({ hasText: `More for ${name}` }).click();

    test('with no remembered account, asks for one or a transaction already recorded', async ({
      page,
      ui,
    }) => {
      const calls = await mockApi(page, { session: 'owner' });
      await page.goto('/bills');
      await cleanerRow(page)
        .getByRole('button', { name: /Mark paid/ })
        .click();

      const dialog = page.getByRole('dialog');
      await expect(dialog).toContainText('Mark Cleaner paid');
      await expect(
        dialog.getByRole('button', { name: 'Use a transaction already recorded' }),
      ).toBeVisible();
      await ui.shot(`bills-mark-paid-choice-${theme}`);
      expect(await ui.a11y(`mark paid choice, ${theme}`)).toBe(0);
      await ui.noOverflow();

      await dialog.getByLabel('Paid from').selectOption({ label: 'Everyday Checking' });
      await dialog.getByRole('button', { name: 'Record it' }).click();
      await expect(page.getByRole('status').filter({ hasText: 'Marked paid' })).toBeVisible();
      const put = calls.find(
        (call) => call.method === 'PUT' && call.path.includes('/occurrences/'),
      );
      expect(put?.body).toMatchObject({
        status: 'PAID',
        paidFromAccountId: 'acc-0001',
        requireTransaction: true,
      });
      ui.noErrors();
    });

    test('opens with the account last used chosen, and records only on the next tap', async ({
      page,
      ui,
    }) => {
      const calls = await mockApi(page, { session: 'owner' });
      await page.goto('/bills');
      // Remember a different account first, through the same choice a person would make.
      await cleanerRow(page)
        .getByRole('button', { name: /Mark paid/ })
        .click();
      const first = page.getByRole('dialog');
      await first.getByLabel('Paid from').selectOption({ label: 'Everyday Checking' });
      await first.getByRole('button', { name: 'Record it' }).click();
      await expect(page.getByRole('status').filter({ hasText: 'Marked paid' })).toBeVisible();

      await cleanerRow(page)
        .getByRole('button', { name: /Mark paid/ })
        .click();
      const dialog = page.getByRole('dialog');
      await expect(dialog.getByLabel('Paid from')).toHaveValue('acc-0001');
      const puts = () =>
        calls.filter((call) => call.method === 'PUT' && call.path.includes('/occurrences/'));
      // The bill names no account, so nothing is recorded until the person confirms.
      expect(puts()).toHaveLength(1);
      await ui.shot(`bills-mark-paid-last-used-${theme}`);
      expect(await ui.a11y(`mark paid, last used chosen, ${theme}`)).toBe(0);
      await ui.noOverflow();
      await dialog.getByRole('button', { name: 'Record it' }).click();
      await expect.poll(() => puts().length).toBe(2);
      ui.noErrors();
    });

    test('with no account at all, says to add one and offers no bare tick', async ({
      page,
      ui,
    }) => {
      await mockApi(page, { session: 'owner' });
      await page.route('**/api/accounts?*', (route) =>
        route.fulfill({
          status: 200,
          contentType: 'application/json',
          body: JSON.stringify({
            content: [],
            page: 0,
            size: 200,
            totalElements: 0,
            totalPages: 0,
          }),
        }),
      );
      await page.goto('/bills');
      await cleanerRow(page)
        .getByRole('button', { name: /Mark paid/ })
        .click();

      const dialog = page.getByRole('dialog');
      await expect(dialog).toContainText('Add an account to record this payment');
      await expect(dialog.getByRole('link', { name: 'Add an account' })).toBeVisible();
      await expect(dialog.getByRole('button', { name: 'Record it' })).toHaveCount(0);
      await ui.shot(`bills-mark-paid-no-account-${theme}`);
      expect(await ui.a11y(`mark paid, no account, ${theme}`)).toBe(0);
      ui.noErrors();
    });

    test('offers a payment already recorded first, chosen, and links it', async ({ page, ui }) => {
      const calls = await mockApi(page, { session: 'owner', recorded: 'suggest' });
      await page.goto('/bills');
      await cleanerRow(page)
        .getByRole('button', { name: /Mark paid/ })
        .click();

      const dialog = page.getByRole('dialog');
      const group = dialog.getByRole('group', { name: 'Already recorded?' });
      const kept = group.getByRole('radio', {
        name: /\$40\.00 to Cleaner on .+, already recorded/,
      });
      await expect(kept).toBeChecked();
      await expect(group.getByRole('radio', { name: 'Record a new one' })).not.toBeChecked();
      await expect(dialog.getByLabel('Paid from')).toHaveCount(0);
      await ui.shot(`bills-mark-paid-recorded-${theme}`);
      expect(await ui.a11y(`mark paid, recorded offered, ${theme}`)).toBe(0);
      await ui.noOverflow();

      await group.getByRole('radio', { name: 'Record a new one' }).check();
      await expect(dialog.getByLabel('Paid from')).toBeVisible();
      await ui.shot(`bills-mark-paid-recorded-new-${theme}`);
      await kept.check();

      await dialog.getByRole('button', { name: 'Mark bill paid' }).click();
      await expect(
        page.getByRole('status').filter({ hasText: 'Linked. The bill is marked paid.' }),
      ).toBeVisible();
      const puts = calls.filter(
        (call) => call.method === 'PUT' && call.path.includes('/occurrences/'),
      );
      expect(puts).toHaveLength(1);
      expect(puts[0].body).toMatchObject({
        status: 'PAID',
        transactionId: 'txn-6001',
        requireTransaction: true,
      });
      expect(puts[0].body).not.toHaveProperty('paidFromAccountId');
      ui.noErrors();
    });

    test('offers the payment already recorded from “Paid from another account…” too', async ({
      page,
      ui,
    }) => {
      await mockApi(page, { session: 'owner', recorded: 'suggest' });
      await page.goto('/bills');
      const row = cleanerRow(page);
      await openMore(row, 'Cleaner');
      await row.getByRole('button', { name: 'Paid from another account…' }).click();

      const dialog = page.getByRole('dialog');
      const group = dialog.getByRole('group', { name: 'Already recorded?' });
      await expect(group.getByRole('radio', { name: /already recorded/ })).toBeChecked();
      await ui.shot(`bills-paid-from-other-recorded-${theme}`);
      expect(await ui.a11y(`paid from another account, recorded offered, ${theme}`)).toBe(0);
      await ui.noOverflow();
      ui.noErrors();
    });

    test('shows "Paid, no transaction" with a way to link one', async ({ page, ui }) => {
      const calls = await mockApi(page, { session: 'owner' });
      await page.goto('/bills');
      // A bare tick, as a release behind would have sent, so the row reads "Paid, no transaction".
      const dueDate = await page.evaluate(async () => {
        // The first Friday of the month on screen: a weekly bill's first occurrence.
        const day = new Date();
        day.setDate(1);
        while (day.getDay() !== 5) {
          day.setDate(day.getDate() + 1);
        }
        const iso = `${day.getFullYear()}-${`${day.getMonth() + 1}`.padStart(2, '0')}-${`${day.getDate()}`.padStart(2, '0')}`;
        await fetch(`/api/bills/bil-0002/occurrences/${iso}`, {
          method: 'PUT',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ status: 'PAID' }),
        });
        return iso;
      });
      await page.reload();

      // Paid shows the latest three until Show all; the bare tick is the oldest Friday.
      const showAll = page.getByRole('button', { name: /^Show all/ });
      await expect(page.getByRole('region', { name: 'Paid', exact: true })).toBeVisible();
      if (await showAll.isVisible()) {
        await showAll.click();
      }
      const row = page.getByRole('listitem').filter({ hasText: 'Paid, no transaction' }).last();
      await expect(row).toBeVisible();
      await expect(row.getByText('Paid, no transaction')).toBeVisible();
      await ui.shot(`bills-paid-no-transaction-${theme}`);
      expect(await ui.a11y(`paid, no transaction, ${theme}`)).toBe(0);
      await ui.noOverflow();

      // Link a transaction is a correction, so it is under the row's More.
      await openMore(row, 'Cleaner');
      await row.getByRole('button', { name: /Link a transaction/ }).click();
      const dialog = page.getByRole('dialog');
      await expect(dialog.getByText('Greenfield Market')).toBeVisible();
      await dialog.getByRole('button', { name: /Use Greenfield Market/ }).click();
      const link = calls.find((call) => call.path.endsWith('/plan-link'));
      expect(link?.body).toEqual({ billId: 'bil-0002', dueDate });
      ui.noErrors();
    });
  });
}

test.describe('the weekly check-in, an overdue bill', () => {
  /** The generated draft, with one overdue bill added to step 1: the fixtures have none. */
  function draftWith(answer: Record<string, unknown> | null) {
    const week = JSON.parse(JSON.stringify(CHECK_IN_API['PUT /api/check-ins/2026-W34']));
    const first = week.steps[0].items[0];
    week.steps[0].items.push({
      ...first,
      itemKey: 'bill.bil-0002.2026-08-14',
      kind: 'OVERDUE_BILL',
      transactionId: null,
      transactionVersion: null,
      date: null,
      amount: null,
      payeeName: null,
      accountId: null,
      accountName: null,
      accountLastFour: null,
      billId: 'bil-0002',
      billName: 'Cleaner',
      dueDate: '2026-08-14',
      expected: { amount: '45.0000', currency: 'USD' },
      usual: null,
      multiple: null,
      skips: null,
      debtPrompt: null,
      answer,
    });
    return week;
  }

  for (const theme of ['light', 'dark'] as const) {
    test(`asks how it was paid, and shows the saved choice, ${theme} theme`, async ({
      page,
      ui,
    }) => {
      await page.addInitScript((value) => localStorage.setItem('budget-owl.theme', value), theme);
      await mockApi(page, { session: 'owner' });
      let saved: Record<string, unknown> | null = null;
      const sent: unknown[] = [];
      await page.route('**/api/check-ins/**', (route) => {
        const request = route.request();
        if (request.method() === 'PUT' && request.url().includes('/answers/')) {
          const body = request.postDataJSON() as Record<string, unknown>;
          sent.push(body);
          saved = {
            choice: 'MARK_PAID',
            categoryId: null,
            categoryName: null,
            billId: 'bil-0002',
            billName: 'Cleaner',
            dueDate: '2026-08-14',
            goalId: null,
            debtId: null,
            amount: null,
            remember: false,
            recordDebtPayment: false,
            byRule: false,
            answeredBy: null,
            version: 1,
            paidFromAccountId: body['paidFromAccountId'] ?? null,
            transactionId: body['transactionId'] ?? null,
          };
          return route.fulfill({ json: draftWith(saved) });
        }
        if (request.method() === 'GET' || request.method() === 'PUT') {
          return route.fulfill({ json: draftWith(saved) });
        }
        return route.fallback();
      });
      await page.goto('/check-in');
      await expect(page.locator('.stepper-line')).toBeVisible();

      await page.getByRole('button', { name: 'Mark paid' }).click();
      const panel = page.locator('.mark-paid-panel');
      await expect(panel).toBeVisible();
      await expect(
        panel.getByRole('button', { name: 'Use a transaction already recorded' }),
      ).toBeVisible();
      await ui.shot(`check-in-mark-paid-choice-${theme}`);
      expect(await ui.a11y(`check-in mark paid, ${theme}`)).toBe(0);
      await ui.noOverflow();

      await panel.getByLabel('Paid from').selectOption({ label: 'Everyday Checking' });
      await panel.getByRole('button', { name: 'Record it' }).click();

      await expect(page.getByText('Paid from Everyday Checking.')).toBeVisible();
      expect(sent[0]).toMatchObject({
        choice: 'MARK_PAID',
        paidFromAccountId: 'acc-0001',
        requireTransaction: true,
      });
      await ui.shot(`check-in-mark-paid-saved-${theme}`);
      ui.noErrors();
    });
  }
});
