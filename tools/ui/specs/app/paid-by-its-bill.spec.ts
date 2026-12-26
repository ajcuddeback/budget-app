import { mockApi } from '../../helpers/mock-api.js';
import { expect, test } from '../../helpers/ui-test.js';

/**
 * Log a payment in a month the debt's bill already paid it down (#176): the sheet says so plainly
 * and records nothing until the person ticks *This is another payment*. The preview is served with
 * `paidByItsBill`; every other figure is the demo's.
 */
test.describe('a payment its bill already recorded', () => {
  test('says so, and needs the person to say it is another', async ({ page, ui }) => {
    await mockApi(page, { session: 'owner' });
    await page.route('**/api/debts/deb-0001/payments/preview', (route) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          currency: 'USD',
          interest: '0.0000',
          principal: '445.0000',
          balanceBefore: '6180.0000',
          balanceAfter: '5735.0000',
          monthInterest: 'ALREADY_CARRIED',
          interestMonth: '2026-08',
          billDatesDue: [],
          paidByItsBill: { amount: '445.0000', paidDate: '2026-08-07' },
        }),
      }),
    );
    await page.goto('/debt-plan/deb-0001');
    await page.getByRole('button', { name: 'Log a payment' }).first().click();
    const sheet = page.getByRole('dialog');
    await expect(sheet.getByText("This debt's bill already recorded")).toBeVisible();
    await expect(
      sheet.getByText('Tick “This is another payment” only if you really made a second payment.'),
    ).toBeVisible();

    await sheet.getByRole('button', { name: 'Record it' }).click();
    await expect(sheet.getByText('Tick this to record a second payment this month.')).toBeVisible();
    await ui.shot('log-payment-paid-by-its-bill');
    expect(await ui.a11y('log a payment, already paid by its bill')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });
});
