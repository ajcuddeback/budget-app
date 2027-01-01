import { mockApi } from '../../helpers/mock-api.js';
import { expect, test } from '../../helpers/ui-test.js';

type Page = import('@playwright/test').Page;

/** Car insurance's row in a section of the Budget page, by its exact name. */
const insuranceIn = (page: Page, section: string) =>
  page
    .getByRole('region', { name: section, exact: true })
    .getByRole('listitem')
    .filter({ has: page.getByText('Car insurance', { exact: true }) });

/**
 * Save up for a bill (#212): `docs/features/save-up-bills.md`, "Screens". Both viewports (the two
 * projects) and both themes. `saveUp: true` is a server that offers it, with Car insurance saving
 * into Emergency Fund (`DEMO_SAVE_UP`); without it the page is as an older server sends it.
 *
 * The rules a redesign must not drop: the saving bill is listed **once**, in Saving up, in one
 * short line, "Saving $40.00/mo · $120.00 of $480.00", with **Set aside** until this month's share
 * is moved; the bill form shows **Save up for it** only for a schedule that allows it, and never
 * offers a card to save into. In the month it is due (`saveUp: 'due'`, `DEMO_SAVE_UP_DUE`), Mark
 * paid reads "Link the bank's transfer from Emergency Fund" when the server found that transfer
 * (`bankTransferToLink`), else "Also move $480.00 from Emergency Fund"; a paid date that moved
 * nothing back offers "Link the bank's transfer", and links that one.
 */
for (const theme of ['light', 'dark'] as const) {
  test.describe(`save up for a bill, ${theme} theme`, () => {
    test.beforeEach(async ({ page }) => {
      // The fixtures live in August 2026: the real clock would show another month.
      await page.clock.setFixedTime(new Date('2026-08-20T12:00:00Z'));
      await page.addInitScript((value) => localStorage.setItem('budget-owl.theme', value), theme);
    });

    test('lists the saving bill once, in one short line, and sets its share aside', async ({
      page,
      ui,
    }) => {
      await mockApi(page, { session: 'owner', saveUp: 'behind' });
      await page.goto('/bills');
      await expect(page.locator('html')).toHaveAttribute('data-theme', theme);

      const saving = page.getByRole('region', { name: 'Saving up' });
      const insurance = saving.getByRole('listitem').filter({ hasText: 'Car insurance' });
      await expect(insurance.getByText('Saving $40.00/mo · $120.00 of $480.00')).toBeVisible();
      await expect(insurance.getByText('$40.00 behind')).toBeVisible();
      const notDue = page.getByRole('region', { name: 'Not due this month' });
      await expect(notDue.getByText('Car insurance')).toHaveCount(0);

      await insurance.scrollIntoViewIfNeeded();
      await ui.shot(`save-up-budget-${theme}`);
      expect(await ui.a11y(`the Budget page with a bill saving up, ${theme}`)).toBe(0);
      await ui.noOverflow();

      await insurance.getByRole('button', { name: /Set aside/ }).click();
      const dialog = page.getByRole('dialog');
      await expect(dialog.getByLabel('Amount')).toHaveValue('40');
      const from = await dialog.getByLabel('From').locator('option').allTextContents();
      expect(from.map((one) => one.trim())).not.toContain('Travel Card');
      await ui.shot(`save-up-set-aside-${theme}`);
      expect(await ui.a11y(`the Set aside window, ${theme}`)).toBe(0);
      await dialog.getByRole('button', { name: 'Set aside' }).click();
      await expect(page.getByText('Set aside.', { exact: true })).toBeVisible();
      await expect(insurance.getByRole('button', { name: /Set aside/ })).toHaveCount(0);
      ui.noErrors();
    });

    test('the bill form offers Save up for it for a yearly bill, into an account that is not a card', async ({
      page,
      ui,
    }) => {
      await mockApi(page, { session: 'owner', saveUp: true });
      await page.goto('/bills');
      await page.getByRole('button', { name: 'Add a bill' }).first().click();
      const dialog = page.getByRole('dialog');
      await expect(dialog.getByRole('switch', { name: 'Save up for it' })).toHaveCount(0);
      await dialog.getByLabel('How often').selectOption('YEARLY');
      await dialog.getByRole('switch', { name: 'Save up for it' }).check();
      const into = await dialog.getByLabel('Into').locator('option').allTextContents();
      expect(into.map((one) => one.trim())).not.toContain('Travel Card');
      await dialog.getByLabel('Into').selectOption({ label: 'Emergency Fund' });
      await dialog.getByRole('switch', { name: 'Save up for it' }).scrollIntoViewIfNeeded();
      await ui.shot(`save-up-bill-form-${theme}`);
      expect(await ui.a11y(`the add-a-bill form with Save up for it, ${theme}`)).toBe(0);
      await ui.noOverflow();
      ui.noErrors();
    });

    test('Mark paid links the bank’s transfer from savings when the server found one', async ({
      page,
      ui,
    }) => {
      const calls = await mockApi(page, {
        session: 'owner',
        saveUp: 'due',
        saveUpBankTransfer: true,
      });
      await page.goto('/bills');
      await insuranceIn(page, 'Still to pay').getByRole('button', { name: 'Mark paid' }).click();
      const dialog = page.getByRole('dialog');
      await expect(dialog.getByLabel('Paid from')).toHaveValue('acc-0001');
      const link = dialog.getByRole('checkbox', {
        name: "Link the bank's transfer from Emergency Fund",
      });
      await expect(link).toBeChecked();
      await expect(dialog.getByText(/Also move/)).toHaveCount(0);
      await ui.shot(`save-up-mark-paid-link-${theme}`);
      expect(await ui.a11y(`the Mark paid window linking the bank's transfer, ${theme}`)).toBe(0);
      await ui.noOverflow();

      await dialog.getByRole('button', { name: 'Record it' }).click();
      await expect(page.getByRole('dialog')).toHaveCount(0);
      const put = calls.find((call) => call.method === 'PUT' && call.path.includes('/bil-0007/'));
      expect(put?.path).toBe('/api/bills/bil-0007/occurrences/2026-08-30');
      expect(put?.body).toMatchObject({ paidFromAccountId: 'acc-0001', moveFromSavings: true });
      ui.noErrors();
    });

    test('Mark paid says Also move when the server found no transfer to link', async ({ page }) => {
      await mockApi(page, { session: 'owner', saveUp: 'due' });
      await page.goto('/bills');
      await insuranceIn(page, 'Still to pay').getByRole('button', { name: 'Mark paid' }).click();
      const dialog = page.getByRole('dialog');
      await expect(
        dialog.getByRole('checkbox', { name: 'Also move $480.00 from Emergency Fund' }),
      ).toBeChecked();
      await expect(dialog.getByText(/Link the bank/)).toHaveCount(0);
    });

    test('a paid date that moved nothing back links the bank’s transfer later', async ({
      page,
      ui,
    }) => {
      const calls = await mockApi(page, {
        session: 'owner',
        saveUp: 'paid',
        saveUpBankTransfer: true,
      });
      await page.goto('/bills');
      const paid = insuranceIn(page, 'Paid');
      const link = paid.getByRole('button', { name: "Link the bank's transfer" });
      await expect(link).toBeVisible();
      await expect(paid.getByRole('button', { name: /^Move / })).toHaveCount(0);
      await paid.scrollIntoViewIfNeeded();
      await ui.shot(`save-up-move-later-link-${theme}`);
      expect(await ui.a11y(`a paid bill offering to link the bank's transfer, ${theme}`)).toBe(0);
      await ui.noOverflow();

      await link.click();
      await expect(page.getByText("Linked the bank's transfer from savings.")).toBeVisible();
      await expect(paid.getByRole('button', { name: "Link the bank's transfer" })).toHaveCount(0);
      const post = calls.find((call) => call.path.endsWith('/move-from-savings'));
      expect(post?.path).toBe('/api/bills/bil-0007/occurrences/2026-08-30/move-from-savings');
      expect(post?.body).toEqual({ transactionId: 'txn-0096' });
      ui.noErrors();
    });

    test('an older server shows no Saving up and no switch', async ({ page, ui }) => {
      await mockApi(page, { session: 'owner' });
      await page.goto('/bills');
      await expect(page.getByRole('region', { name: 'Not due this month' })).toBeVisible();
      await expect(page.getByRole('region', { name: 'Saving up' })).toHaveCount(0);
      await page.getByRole('button', { name: 'Add a bill' }).first().click();
      const dialog = page.getByRole('dialog');
      await dialog.getByLabel('How often').selectOption('YEARLY');
      await expect(dialog.getByRole('switch', { name: 'Save up for it' })).toHaveCount(0);
      ui.noErrors();
    });
  });
}
