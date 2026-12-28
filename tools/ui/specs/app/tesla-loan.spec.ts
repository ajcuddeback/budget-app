import { mockApi } from '../../helpers/mock-api.js';
import { expect, test } from '../../helpers/ui-test.js';

/**
 * The owner's Tesla loan (0.8.2), `docs/features/bills-and-income.md`, "Which date, and which bill
 * first" and "A payment on the wrong date, or one that never reached its loan".
 *
 * - Linking a bank row offers each bill once, on its date nearest the payment, with the others
 *   behind "Another date"; the debt box starts ticked; a different amount is said plainly.
 * - A payment linked to a date it is not near says so on Bills, with **Move it**; a paid date whose
 *   row never reached the loan offers **Record it on {debt}**. Nothing moves without the tap.
 *
 * The demo has no such loan, so the two reads are answered here, in the API's own shape.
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

const occurrence = (dueDate: string, extra: Record<string, unknown> = {}) => ({
  billId: LOAN_BILL.id,
  dueDate,
  expectedAmount: '441.9000',
  status: 'DUE',
  actualAmount: null,
  paidDate: null,
  transactionId: null,
  statusSource: 'MANUAL',
  recorded: false,
  overdue: false,
  surprising: false,
  beforeStart: false,
  afterEnd: false,
  version: null,
  ...extra,
});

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

  test('a payment on the wrong date says so on Bills and moves with one tap', async ({
    page,
    ui,
  }) => {
    await mockApi(page, { session: 'owner' });
    let movedTo: unknown = null;
    await page.route(
      (url) => url.pathname === '/api/bills',
      (route) =>
        route.request().method() === 'GET'
          ? route.fulfill({
              status: 200,
              contentType: 'application/json',
              body: JSON.stringify({
                content: [
                  {
                    ...LOAN_BILL,
                    occurrences: [
                      occurrence('2026-08-06', { overdue: true }),
                      occurrence('2026-08-20', {
                        status: 'PAID',
                        actualAmount: '886.7900',
                        paidDate: '2026-08-07',
                        transactionId: 'txn-0010',
                        paidFromAccountId: 'acc-0001',
                        paidFromAccountName: 'Everyday Checking',
                        recorded: true,
                        version: 0,
                        belongsOn: '2026-08-06',
                        debtNotPaidDown: false,
                      }),
                    ],
                  },
                ],
                total: '1328.6900',
                outstanding: '441.9000',
                overdue: '441.9000',
                currency: 'USD',
                byAccount: [],
              }),
            })
          : route.fallback(),
    );
    await page.route(
      (url) => url.pathname.endsWith('/occurrences/2026-08-20/move'),
      (route) => {
        movedTo = route.request().postDataJSON();
        return route.fulfill({
          status: 200,
          contentType: 'application/json',
          body: JSON.stringify(occurrence('2026-08-06', { status: 'PAID' })),
        });
      },
    );
    await page.goto('/bills');

    await expect(
      page.getByText('Paid Aug 7, 2026, which looks like the Aug 6, 2026 payment.'),
    ).toBeVisible();
    await ui.shot('tesla-loan-bills-move');
    expect(await ui.a11y('Bills, a payment on the wrong date')).toBe(0);
    await ui.noOverflow();
    await page.getByRole('button', { name: 'Move it to Aug 6, 2026' }).click();

    await expect(page.getByRole('status').filter({ hasText: 'Moved.' })).toBeVisible();
    expect(movedTo).toEqual({ to: '2026-08-06' });
    ui.noErrors();
  });
});
