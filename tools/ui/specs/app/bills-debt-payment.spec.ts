import { mockApi } from '../../helpers/mock-api.js';
import { expect, test } from '../../helpers/ui-test.js';

/**
 * Mark paid records the debt payment too: `docs/features/bills-and-income.md`, "Mark paid records
 * the debt payment too (#127)".
 *
 * What these hold in place:
 *
 * - **A bill that pays a debt asks**, with the box ticked, rather than deciding on one tap.
 * - **The box sends `recordDebtPayment: true`** with the account the money came from, and nothing
 *   about the debt when unticked.
 * - **A bill with no debt shows no box.**
 *
 * The Car payment bill is the demo's debt-linked bill (the Car loan).
 */

const carPayment = (page: import('@playwright/test').Page) =>
  page
    .getByRole('region', { name: 'Your bills' })
    .getByRole('listitem')
    .filter({ hasText: 'Car payment' })
    .first();

test.describe('Mark paid, for a bill that pays a debt', () => {
  test('shows the box ticked, and sends the debt payment with the account', async ({
    page,
    ui,
  }) => {
    const calls = await mockApi(page, { session: 'owner' });
    await page.goto('/bills');

    await carPayment(page)
      .getByRole('button', { name: /Mark paid/ })
      .first()
      .click();

    const dialog = page.getByRole('dialog');
    const box = dialog.getByLabel('Also record this against Car loan');
    await expect(dialog).toContainText('Mark Car payment paid');
    await expect(dialog).toContainText('Logs the payment on Car loan');
    await dialog.getByLabel('Paid from').selectOption({ label: 'Everyday Checking' });
    await expect(box).toBeChecked();

    await ui.shot('bills-mark-paid-debt');
    expect(await ui.a11y('the Mark paid choice for a debt bill')).toBe(0);
    await ui.noOverflow();

    await dialog.getByRole('button', { name: 'Record it' }).click();
    await expect
      .poll(() =>
        calls.some((call) => call.method === 'PUT' && call.path.includes('/occurrences/')),
      )
      .toBe(true);
    const put = calls.find((call) => call.method === 'PUT');
    expect(put?.body).toMatchObject({
      status: 'PAID',
      paidFromAccountId: 'acc-0001',
      recordDebtPayment: true,
    });
    ui.noErrors();
  });

  test('sends nothing about the debt when the box is unticked', async ({ page }) => {
    const calls = await mockApi(page, { session: 'owner' });
    await page.goto('/bills');

    await carPayment(page)
      .getByRole('button', { name: /Mark paid/ })
      .first()
      .click();
    const dialog = page.getByRole('dialog');
    await dialog.getByLabel('Paid from').selectOption({ label: 'Everyday Checking' });
    await dialog.getByLabel('Also record this against Car loan').uncheck();
    await dialog.getByRole('button', { name: 'Record it' }).click();

    await expect
      .poll(() =>
        calls.some((call) => call.method === 'PUT' && call.path.includes('/occurrences/')),
      )
      .toBe(true);
    const put = calls.find((call) => call.method === 'PUT');
    expect(put?.body).not.toHaveProperty('recordDebtPayment');
  });

  test('is disabled until an account is chosen, and absent for a bill with no debt', async ({
    page,
  }) => {
    await mockApi(page, { session: 'owner' });
    await page.goto('/bills');

    await carPayment(page)
      .getByRole('button', { name: /Mark paid/ })
      .first()
      .click();
    const box = page.getByRole('dialog').getByLabel('Also record this against Car loan');
    await expect(box).toBeDisabled();
    await expect(box).not.toBeChecked();
    await page.getByRole('dialog').getByRole('button', { name: 'Cancel' }).click();

    await page
      .getByRole('region', { name: 'Your bills' })
      .getByRole('listitem')
      .filter({ hasText: 'Cleaner' })
      .getByRole('button', { name: /Mark paid/ })
      .first()
      .click();
    await expect(page.getByRole('dialog')).toContainText('Mark Cleaner paid');
    await expect(page.getByRole('dialog').getByRole('checkbox')).toHaveCount(0);
  });
});

test.describe('Mark paid, for a bill that pays a debt, in the dark theme', () => {
  test('reads correctly in the dark', async ({ page, ui }) => {
    await page.addInitScript(() => localStorage.setItem('budget-owl.theme', 'dark'));
    await mockApi(page, { session: 'owner' });
    await page.goto('/bills');
    await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');

    await carPayment(page)
      .getByRole('button', { name: /Mark paid/ })
      .first()
      .click();
    await page
      .getByRole('dialog')
      .getByLabel('Paid from')
      .selectOption({ label: 'Everyday Checking' });
    await ui.shot('bills-mark-paid-debt-dark');
    expect(await ui.a11y('the Mark paid choice for a debt bill, dark')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });
});
