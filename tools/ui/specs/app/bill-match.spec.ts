import { DEMO_BILL_MATCHES } from '../../fixtures/bill-matches.js';
import { mockApi } from '../../helpers/mock-api.js';
import { expect, test } from '../../helpers/ui-test.js';

/**
 * A bill matched by how it shows on the statement (#163, ADR-0083,
 * `docs/features/bills-and-income.md`, "How it shows on your statement"). The rules a redesign must
 * not drop:
 *
 * - **The bill form shows one text box**; the match kind and an account are behind More options.
 * - **What was marked on its own is counted in Home's one quiet line**, with Review (Needs you)
 *   and Undo.
 * - **What is not certain is one item in the one Needs you list**, never its own card.
 * - **A viewer sees everything and no action.**
 */

const DEMO_NOW = new Date('2026-08-20T12:00:00Z');

const billNamed = (page: import('@playwright/test').Page, name: string) =>
  page
    .getByRole('region', { name: 'Your bills' })
    .getByRole('listitem')
    .filter({ has: page.getByText(name, { exact: true }) })
    .first();

/**
 * Opens a bill's form from its row (Redesign A): Paid shows the latest three until Show all, and
 * Edit is under the row's More.
 */
async function editBill(page: import('@playwright/test').Page, name: string): Promise<void> {
  const row = billNamed(page, name);
  await expect(page.getByRole('region', { name: 'Paid', exact: true })).toBeVisible();
  const showAll = page.getByRole('button', { name: /^Show all/ });
  if (!(await row.isVisible()) && (await showAll.isVisible())) {
    await showAll.click();
  }
  await row
    .locator('summary')
    .filter({ hasText: `More for ${name}` })
    .click();
  await row.getByRole('button', { name: 'Edit', exact: true }).click();
}

for (const theme of ['light', 'dark'] as const) {
  test.describe(`statement names, ${theme}`, () => {
    test.beforeEach(async ({ page }) => {
      await page.clock.setFixedTime(DEMO_NOW);
      if (theme === 'dark') {
        await page.addInitScript(() => localStorage.setItem('budget-owl.theme', 'dark'));
      }
    });

    test('the bill form: how it shows on your statement, with a preview', async ({ page, ui }) => {
      await mockApi(page, { session: 'owner', billMatches: 'demo' });
      await page.goto('/bills?period=2026-08');
      await editBill(page, 'Phone');

      const dialog = page.getByRole('dialog', { name: 'Edit bill' });
      const field = dialog.getByLabel('How it shows on your statement');
      await expect(field).toHaveValue('METRO MOBILE');
      await expect(dialog.getByText('Matches 3 recent rows, like METRO MOBILE 0715')).toBeVisible();
      await field.scrollIntoViewIfNeeded();
      await ui.shot(`bill-statement-name-${theme}`);
      expect(await ui.a11y(`bill form statement name, ${theme}`)).toBe(0);

      await dialog.getByText('More options').click();
      await expect(dialog.getByLabel('Match when the name').first()).toHaveValue('CONTAINS');
      await ui.shot(`bill-statement-name-more-${theme}`);
      await ui.noOverflow();
      ui.noErrors();
    });

    test("Home's one line for what was matched, and Review with Undo", async ({ page, ui }) => {
      await mockApi(page, { session: 'owner', billMatches: 'demo' });
      await page.goto('/home');

      // One line for everything matched on its own: the bank's pairs and the bills marked paid.
      const line = page.getByText('Budget Owl matched 2 things from your bank');
      await expect(line).toBeVisible();
      await expect(page.getByText('Budget Owl marked 2 bills paid')).toHaveCount(0);
      await ui.shot(`home-bill-marks-${theme}`);
      expect(await ui.a11y(`home with bill marks, ${theme}`)).toBe(0);
      await ui.noOverflow();

      await page.getByRole('link', { name: 'Review' }).click();
      await expect(page).toHaveURL(/\/needs-you/);
      const matched = page.getByRole('region', { name: 'Matched from your bank' });
      await expect(
        matched.getByText('Marked Rent paid: $1,450.00 from Everyday Checking on Aug 3, 2026'),
      ).toBeVisible();
      await ui.shot(`home-bill-marks-review-${theme}`);
      expect(await ui.a11y(`bill marks review, ${theme}`)).toBe(0);

      await matched.getByRole('button', { name: 'Undo Rent' }).click();
      await expect(matched.getByText('Marked Rent paid')).toHaveCount(0);
      ui.noErrors();
    });

    test('a bill question in Needs you, answered in one tap', async ({ page, ui }) => {
      await mockApi(page, { session: 'owner', billMatches: 'demo' });
      await page.goto('/check-in');

      const ask = page.getByRole('listitem').filter({ hasText: 'Phone: $184.60 on Aug 19, 2026' });
      await expect(ask).toBeVisible();
      await expect(ask.getByText('Usually $98.00–$142.00. Is it this bill?')).toBeVisible();
      await ask.scrollIntoViewIfNeeded();
      await ui.shot(`check-in-bill-question-${theme}`);
      expect(await ui.a11y(`bill question, ${theme}`)).toBe(0);
      await ui.noOverflow();

      await ask.getByRole('button', { name: 'Mark paid' }).click();
      await expect(page.getByText('Phone: $184.60 on Aug 19, 2026')).toHaveCount(0);
      ui.noErrors();
    });

    test('the same question on Bills & income, under Still to pay', async ({ page, ui }) => {
      await mockApi(page, { session: 'owner', billMatches: 'demo' });
      // The demo's question is about Phone, already paid; this one is about a Cleaner still due.
      let answered = false;
      const cleanerAsk = {
        ...DEMO_BILL_MATCHES.asks[0],
        id: 'ask-0021',
        amount: '52.0000',
        payeeName: 'SPARKLE CLEAN',
        choices: [
          {
            billId: 'bil-0002',
            billName: 'Cleaner',
            dueDate: '2026-08-21',
            low: '40.0000',
            high: '40.0000',
            amountVaries: false,
          },
        ],
      };
      await page.route('**/api/bill-matches', (route) =>
        route.request().method() === 'GET'
          ? route.fulfill({
              json: {
                ...DEMO_BILL_MATCHES,
                asks: answered ? [] : [cleanerAsk, ...DEMO_BILL_MATCHES.asks],
                asksTotal: answered ? 1 : 2,
              },
            })
          : route.fallback(),
      );
      await page.route('**/api/bill-matches/ask-0021/mark-paid', (route) => {
        answered = true;
        return route.fulfill({ status: 204 });
      });
      await page.goto('/bills?period=2026-08');

      const asked = page.getByTestId('bill-asks');
      const ask = asked
        .getByRole('listitem')
        .filter({ hasText: 'Cleaner: $52.00 on Aug 19, 2026' });
      await expect(ask).toBeVisible();
      await expect(ask.getByText('Usually $40.00. Is it this bill?')).toBeVisible();
      // Phone's question is about a date already paid, so it stays on Needs you alone.
      await expect(asked.getByText(/^Phone:/)).toHaveCount(0);
      // It sits under the Still to pay list, inside its card.
      const due = page.getByRole('region', { name: /Still to pay/ });
      await expect(due.getByTestId('bill-asks')).toHaveCount(1);
      await ask.scrollIntoViewIfNeeded();
      await ui.shot(`bills-bill-question-${theme}`);
      expect(await ui.a11y(`bills with a bill question, ${theme}`)).toBe(0);
      await ui.noOverflow();

      await ask.getByRole('button', { name: 'Mark paid' }).click();
      await expect(asked).toHaveCount(0);
      expect(answered, 'Mark paid answered the question').toBe(true);
      ui.noErrors();
    });
  });
}

test('a viewer reads the line and the question and has no action', async ({ page, ui }) => {
  await page.clock.setFixedTime(DEMO_NOW);
  await mockApi(page, { session: 'viewer', billMatches: 'demo' });
  await page.goto('/check-in');

  const ask = page.getByRole('listitem').filter({ hasText: 'Phone: $184.60 on Aug 19, 2026' });
  await expect(ask).toBeVisible();
  await expect(ask.getByRole('button')).toHaveCount(0);
  ui.noErrors();
});

/**
 * #170: "Match to a bill or debt" on a row, and "Count the extra" in Needs you. The rules a redesign
 * must not drop:
 *
 * - **One button** on the transaction form; its picker holds the bills and the open debts.
 * - **A debt's payment from a row writes no second row**: `recordTransaction` false, the row named.
 * - **"Count the extra?" is one inbox item with two answers**; Not this bill is one tap further in.
 */
const COUNT_EXTRA_ASK = {
  ...DEMO_BILL_MATCHES.asks[0],
  id: 'ask-0170',
  transactionId: 'txn-9170',
  amount: '450.0000',
  payeeName: 'ALLY AUTO',
  choices: [
    {
      billId: 'bil-0004',
      billName: 'Car payment',
      dueDate: '2026-08-15',
      low: '342.0000',
      high: '342.0000',
      amountVaries: false,
    },
  ],
  countExtra: {
    plannedExtraId: 'pex-0170',
    month: '2026-08',
    amount: '108.0000',
    debtId: 'deb-0002',
    debtName: 'Car loan',
  },
};

for (const theme of ['light', 'dark'] as const) {
  test.describe(`Match to a bill or debt and Count the extra (#170), ${theme}`, () => {
    test.beforeEach(async ({ page }) => {
      await page.clock.setFixedTime(DEMO_NOW);
      if (theme === 'dark') {
        await page.addInitScript(() => localStorage.setItem('budget-owl.theme', 'dark'));
      }
    });

    test('Count the extra: two answers, Not this bill one tap further in', async ({ page, ui }) => {
      const calls = await mockApi(page, { session: 'owner', billMatches: 'demo' });
      let answered = false;
      await page.route('**/api/bill-matches', (route) =>
        route.request().method() === 'GET'
          ? route.fulfill({
              json: {
                ...DEMO_BILL_MATCHES,
                asks: answered ? [] : [COUNT_EXTRA_ASK],
                asksTotal: answered ? 0 : 1,
              },
            })
          : route.fallback(),
      );
      await page.route('**/api/bill-matches/ask-0170/mark-paid', (route) => {
        answered = true;
        return route.fallback();
      });
      await page.goto('/check-in');

      const ask = page
        .getByRole('listitem')
        .filter({ hasText: "Count the extra $108.00 toward August 2026's planned extra?" });
      await expect(ask).toBeVisible();
      await expect(
        ask.getByText('Car payment: $450.00 on Aug 19, 2026. Usually $342.00.'),
      ).toBeVisible();
      await expect(ask.getByRole('button', { name: 'Not this bill' })).toBeHidden();
      await ask.scrollIntoViewIfNeeded();
      await ui.shot(`check-in-count-extra-${theme}`);
      expect(await ui.a11y(`count the extra, ${theme}`)).toBe(0);
      await ui.noOverflow();

      await ask.getByText('Other answers').click();
      await expect(ask.getByRole('button', { name: 'Not this bill' })).toBeVisible();

      await ask.getByRole('button', { name: 'Yes, count it' }).click();
      await expect(page.getByText('Count the extra $108.00')).toHaveCount(0);
      const sent = calls.find((call) => call.path === '/api/bill-matches/ask-0170/mark-paid');
      expect(sent?.body).toEqual({ billId: 'bil-0004', dueDate: '2026-08-15', countExtra: true });
      ui.noErrors();
    });

    test('Match to a bill or debt: a debt records its payment from the row', async ({
      page,
      ui,
    }) => {
      await mockApi(page, { session: 'owner', billMatches: 'demo' });
      let sent: unknown = null;
      let corrected: unknown = null;
      await page.route('**/api/debt-plan/planned-extras?**', (route) =>
        route.fulfill({
          json: {
            content: [
              {
                id: 'pex-0170',
                debtId: 'deb-0002',
                debtName: 'Car loan',
                month: '2026-08',
                currency: 'USD',
                amount: '500.0000',
                note: null,
                paid: '0.0000',
                remaining: '500.0000',
                counted: '500.0000',
                target: { debtId: 'deb-0002', name: 'Car loan', reason: null },
                version: 0,
              },
            ],
            page: 0,
            size: 100,
            totalElements: 1,
            totalPages: 1,
          },
        }),
      );
      await page.route('**/api/debts/deb-0002/payments', (route) => {
        if (route.request().method() !== 'POST') {
          return route.fallback();
        }
        sent = route.request().postDataJSON();
        return route.fulfill({ status: 201, json: { id: 'pay-0170', version: 0 } });
      });
      await page.route('**/api/debts/deb-0002/payments/pay-0170', (route) => {
        corrected = route.request().postDataJSON();
        return route.fulfill({ json: { id: 'pay-0170', version: 1 } });
      });
      await page.goto('/transactions');
      await page
        .locator('.ledger')
        .getByRole('listitem')
        .filter({ hasText: 'Greenfield Market' })
        .getByRole('button', { name: /^Edit/ })
        .first()
        .click();
      const dialog = page.getByRole('dialog');
      await dialog.getByRole('button', { name: 'Match to a bill or debt' }).click();
      const debts = dialog.getByRole('group', { name: 'Debts' });
      await expect(dialog.getByRole('group', { name: 'Bills' })).toBeVisible();
      // A tap applies; the form keeps its one Save and Cancel.
      await expect(dialog.getByRole('button', { name: 'Save', exact: true })).toHaveCount(1);
      await debts.scrollIntoViewIfNeeded();
      await ui.shot(`transaction-match-open-${theme}`);
      expect(await ui.a11y(`match to a bill or debt, open, ${theme}`)).toBe(0);
      await ui.noOverflow();

      await debts.getByRole('button', { name: 'Car loan' }).click();
      await expect(dialog.getByText('Saved. This row is a payment on Car loan.')).toBeVisible();
      expect(sent).toMatchObject({ transactionId: expect.any(String), recordTransaction: false });
      const box = dialog.getByLabel("Counts toward August 2026's planned extra");
      await box.check();
      await expect.poll(() => corrected).toMatchObject({ plannedExtraId: 'pex-0170' });
      await box.scrollIntoViewIfNeeded();
      await ui.shot(`transaction-match-debt-${theme}`);
      expect(await ui.a11y(`match to a bill or debt, ${theme}`)).toBe(0);
      await ui.noOverflow();
      ui.noErrors();
    });
  });
}
