import { mockApi } from '../../helpers/mock-api.js';
import { expect, test } from '../../helpers/ui-test.js';

/**
 * The owner's Tesla loan (0.8.2), `docs/features/bills-and-income.md`, "Which date, and which bill
 * first".
 *
 * - Linking a bank row offers each bill once, on its date nearest the payment, with the others
 *   behind "Another date"; the debt box starts ticked; a different amount is said plainly.
 *
 * The demo has no such loan, so the reads are answered here, in the API's own shape.
 */

const LOAN_BILL = {
  id: 'bil-0099',
  name: 'Tesla Loan',
  categoryId: null,
  categoryName: null,
  categoryParentName: null,
  expectedAmount: '441.9000',
  currency: 'USD',
  schedule: {
    kind: 'FORTNIGHTLY',
    dayOfMonth: null,
    month: null,
    dayOfWeek: 'THURSDAY',
    anchorDate: '2026-08-06',
  },
  amountVaries: false,
  tolerance: null,
  active: true,
  startDate: '2026-08-06',
  paidFromAccountId: null,
  paidFromAccountName: null,
  debtId: 'debt-0099',
  debtName: 'Tesla Loan',
  debtPrompt: true,
  mappings: [],
  createdAt: '2026-07-01T09:00:00Z',
  updatedAt: '2026-08-01T09:00:00Z',
  version: 0,
};

const candidate = (dueDate: string, overdue = false) => ({
  billId: LOAN_BILL.id,
  billName: 'Tesla Loan',
  dueDate,
  expectedAmount: '441.9000',
  tolerance: null,
  overdue,
  amountMatches: false,
  suggested: false,
  suggestedBy: null,
  debtId: 'debt-0099',
  debtName: 'Tesla Loan',
  debtPrompt: true,
  paidWithoutTransaction: false,
  existingPayment: null,
});

test.describe('the Tesla loan (0.8.2)', () => {
  test('linking a bank row offers the nearest date, ticks the loan, and says the amount', async ({
    page,
    ui,
  }) => {
    const calls = await mockApi(page, { session: 'owner' });
    await page.route(
      (url) => url.pathname === '/api/transactions/txn-0010/plan-candidates',
      (route) =>
        route.fulfill({
          status: 200,
          contentType: 'application/json',
          body: JSON.stringify({
            transactionId: 'txn-0010',
            kind: 'BILL',
            reason: null,
            currency: 'USD',
            bills: [
              candidate('2026-08-20', true),
              candidate('2026-09-03'),
              candidate('2026-09-17'),
            ],
            income: [],
            truncated: false,
          }),
        }),
    );
    await page.goto('/transactions');
    await page
      .locator('.ledger')
      .getByRole('listitem')
      .filter({ hasText: 'Greenfield Market' })
      .getByRole('button', { name: /Link to a bill/ })
      .click();

    const panel = page.getByRole('region', { name: 'Is this a bill?' });
    await expect(panel.getByRole('radio')).toHaveCount(1);
    await panel.getByLabel(/Tesla Loan/).check();
    await expect(panel.getByLabel('Also record this against Tesla Loan')).toBeChecked();
    await expect(panel).toContainText('The bill stays as it is.');
    await ui.shot('tesla-loan-link-nearest');
    expect(await ui.a11y('the link card, nearest date first')).toBe(0);
    await ui.noOverflow();

    await panel.getByRole('button', { name: 'Another date' }).click();
    await expect(panel.getByRole('radio')).toHaveCount(3);
    await panel.getByRole('button', { name: 'Only the nearest dates' }).click();
    await panel.getByRole('button', { name: 'Mark bill paid' }).click();

    const link = calls.find((call) => call.path === '/api/transactions/txn-0010/plan-link');
    expect(link?.body).toEqual({
      billId: LOAN_BILL.id,
      dueDate: '2026-08-20',
      recordDebtPayment: true,
    });
    ui.noErrors();
  });
});

test.describe('a payment that may already be on the loan (0.8.3)', () => {
  test('says so, keeps the box, sends no second payment, and says Needs you asks', async ({
    page,
    ui,
  }) => {
    await mockApi(page, { session: 'owner' });
    const sent: unknown[] = [];
    await page.route(
      (url) => url.pathname === '/api/transactions/txn-0010/plan-candidates',
      (route) =>
        route.fulfill({
          status: 200,
          contentType: 'application/json',
          body: JSON.stringify({
            transactionId: 'txn-0010',
            kind: 'BILL',
            reason: null,
            currency: 'USD',
            bills: [
              {
                ...candidate('2026-08-20', true),
                existingPayment: { amount: '441.9000', date: '2026-08-14', mayBe: true },
              },
            ],
            income: [],
            truncated: false,
          }),
        }),
    );
    await page.route(
      (url) => url.pathname === '/api/transactions/txn-0010/plan-link',
      (route) => {
        sent.push(route.request().postDataJSON());
        return route.fulfill({
          status: 200,
          contentType: 'application/json',
          body: JSON.stringify({
            transactionId: 'txn-0010',
            kind: 'BILL',
            billId: LOAN_BILL.id,
            billName: 'Tesla Loan',
            dueDate: '2026-08-20',
            incomeSourceId: null,
            incomeSourceName: null,
            payDate: null,
            amount: '441.9000',
            currency: 'USD',
            statusSource: 'MANUAL',
            ruleRemembered: false,
            debtPaymentRecorded: false,
            debtPaymentSkipped: 'ASKED',
          }),
        });
      },
    );
    await page.goto('/transactions');
    await page
      .locator('.ledger')
      .getByRole('listitem')
      .filter({ hasText: 'Greenfield Market' })
      .getByRole('button', { name: /Link to a bill/ })
      .click();

    const panel = page.getByRole('region', { name: 'Is this a bill?' });
    await panel.getByLabel(/Tesla Loan/).check();
    await expect(panel).toContainText('This may already be on the loan');
    await expect(panel.getByLabel('Also record this against Tesla Loan')).toBeChecked();
    await ui.shot('tesla-loan-may-be-on-the-loan');
    expect(await ui.a11y('the link card, may already be on the loan')).toBe(0);
    await ui.noOverflow();

    await panel.getByRole('button', { name: 'Mark bill paid' }).click();

    await expect(page.getByText("We'll ask you in Needs you about the loan.")).toBeVisible();
    expect(sent).toEqual([
      { billId: LOAN_BILL.id, dueDate: '2026-08-20', recordDebtPayment: true },
    ]);
    ui.noErrors();
  });
});
