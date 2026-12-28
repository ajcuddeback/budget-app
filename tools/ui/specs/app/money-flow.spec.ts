import {
  detailPanel,
  ledgerRow,
  openAddSpending,
  openLedger,
  openRow,
  panelRow,
  formDialog,
} from '../../helpers/ledger.js';
import { DEMO_ENVELOPES } from '../../fixtures/demo-data.js';
import { type ApiCall, mockApi } from '../../helpers/mock-api.js';
import { expect, test } from '../../helpers/ui-test.js';

/**
 * Money flow, step 1: `docs/features/money-flow.md`.
 *
 * One action records a real payment once, in both places. The assertions here are the rules a
 * redesign must not drop:
 *
 * - **"Not from an account" is always offered**, and is what a person who never chose an account
 *   opens on. Recording the plan item alone stays valid everywhere.
 * - **A plan item says which account paid it, and that opens its transaction.**
 * - **A transaction row says what it fulfils** in its one chip, and spending that fulfils nothing
 *   can be put in an envelope from the row's detail panel.
 * - Each page opens with one line saying what it is for and how it connects.
 */

/**
 * Redesign A: Paid shows the latest three until Show all, and "Paid from …" sits under the row's
 * More. Opens both, so a paid row and its account link are on screen.
 */
async function openPaid(page: import('@playwright/test').Page): Promise<void> {
  await expect(page.getByRole('heading', { name: 'Paid', exact: true })).toBeVisible();
  const showAll = page.getByRole('button', { name: /^Show all/ });
  if (await showAll.count()) await showAll.click();
}

const OTHER_AMOUNT = 'Paid a different amount…';

const PAGES = [
  ['/budget', /Your plan for the month/],
  ['/bills', /Mark one paid from an account/],
  ['/transactions', /Everything that moved in your accounts/],
] as const;

for (const theme of ['light', 'dark'] as const) {
  test.describe(`money flow, as an owner, ${theme}`, () => {
    let calls: ApiCall[];
    test.beforeEach(async ({ page }) => {
      if (theme === 'dark') {
        await page.addInitScript(() => localStorage.setItem('budget-owl.theme', 'dark'));
      }
      calls = await mockApi(page, { session: 'owner' });
    });

    test('each page says what it is for', async ({ page, ui }) => {
      for (const [path, line] of PAGES) {
        await page.goto(path);
        await expect(page.locator('.page-lede')).toContainText(line);
      }
      ui.noErrors();
    });

    test('logging spending can name the account it was paid with', async ({ page, ui }) => {
      await page.goto('/budget');
      await page.getByRole('button', { name: /^Groceries, / }).click();
      await page
        .getByRole('dialog', { name: 'Groceries' })
        .getByRole('button', { name: 'Log spend' })
        .click();

      const dialog = page.getByRole('dialog', { name: /Log spend in Groceries/ });
      const paidWith = dialog.getByLabel('Paid with');
      await expect(paidWith).toHaveValue('');
      await expect(paidWith.locator('option').first()).toHaveText('Not from an account');
      await dialog.getByLabel('Amount').fill('18.40');
      await paidWith.selectOption({ label: 'Everyday Checking' });

      await ui.shot(`money-flow-paid-with-${theme}`);
      expect(await ui.a11y(`paid with, ${theme}`)).toBe(0);

      await dialog.getByRole('button', { name: 'Log it' }).click();
      await expect(dialog).toHaveCount(0);
      ui.noErrors();
    });

    test('the log says which account paid and opens its transaction', async ({ page, ui }) => {
      await page.goto('/budget');
      await page.getByRole('button', { name: /^Groceries, / }).click();

      const log = page.getByRole('dialog', { name: 'Groceries' });
      await expect(log.getByRole('link', { name: 'Paid from Everyday Checking' })).toHaveCount(2);
      await ui.shot(`money-flow-envelope-log-${theme}`);
      expect(await ui.a11y(`envelope log with accounts, ${theme}`)).toBe(0);

      await log.getByRole('link', { name: 'Paid from Everyday Checking' }).first().click();
      await expect(page).toHaveURL(/\/transactions\?transaction=txn-0006/);
      // It opens on that transaction, in its detail panel.
      await expect(
        detailPanel(page).getByRole('heading', { name: 'Greenfield Market' }),
      ).toBeVisible();
      await expect(detailPanel(page).getByText('-$104.75')).toBeVisible();
      ui.noErrors();
    });

    test('a bill paid from an account says so, and paying asks which', async ({ page, ui }) => {
      await page.goto('/bills');
      await openPaid(page);
      const paidFrom = page.getByRole('link', {
        name: 'Paid from Everyday Checking',
        includeHidden: true,
      });
      await page
        .locator('li.occurrence')
        .filter({ has: paidFrom })
        .first()
        .locator('summary')
        .first()
        .click();

      const rent = page.locator('.occurrence').filter({ hasText: 'Paid' }).first();
      await expect(
        page.getByRole('link', { name: 'Paid from Everyday Checking' }).first(),
      ).toBeVisible();
      await ui.shot(`money-flow-bills-${theme}`);
      await expect(rent).toBeVisible();

      const due = page
        .locator('.occurrence')
        .filter({ has: page.getByRole('button', { name: 'Mark paid' }) })
        .first();
      await due.locator('summary').click();
      await due.getByRole('button', { name: OTHER_AMOUNT }).click();
      const dialog = page.getByRole('dialog');
      await expect(dialog.getByLabel('Paid from')).toHaveValue('');
      await dialog.getByLabel('Paid from').selectOption({ label: 'Everyday Checking' });

      await ui.shot(`money-flow-paid-from-${theme}`);
      expect(await ui.a11y(`paid from, ${theme}`)).toBe(0);
      ui.noErrors();
    });

    test('a transaction row says what it fulfils, and the rest can be put in an envelope', async ({
      page,
      ui,
    }) => {
      await openLedger(page);

      await expect(
        ledgerRow(page, 'Greenfield Market, minus $104.75').getByText('Groceries envelope'),
      ).toBeVisible();
      await expect(ledgerRow(page, 'Fairview Lettings').getByText('Paid Rent bill')).toBeVisible();
      await ui.shot(`money-flow-ledger-${theme}`);
      expect(await ui.a11y(`ledger with chips, ${theme}`)).toBe(0);

      const panel = await openRow(page, 'Corner Kitchen');
      await panelRow(panel, 'Put in an envelope').click();
      const dialog = formDialog(page);
      await dialog.getByLabel('Envelope').selectOption({ label: 'Eating Out' });
      await ui.shot(`money-flow-put-in-envelope-${theme}`);
      expect(await ui.a11y(`put in envelope, ${theme}`)).toBe(0);
      await dialog.getByRole('button', { name: 'Put in envelope' }).click();
      await expect(formDialog(page)).toHaveCount(0);
      await expect(
        page.getByRole('status').filter({ hasText: 'Put in the envelope.' }),
      ).toBeVisible();
      // An entry on the envelope, naming the transaction: the account is not touched again.
      const eatingOut = DEMO_ENVELOPES.find(
        (one) => one.name === 'Eating Out' && one.period === '2026-08',
      );
      const entry = calls.find(
        (call) => call.method === 'POST' && call.path === `/api/envelopes/${eatingOut?.id}/entries`,
      );
      expect(entry?.body).toEqual({ transactionId: 'txn-0005' });

      // "Which envelope?" offers the envelopes of the month the date is in; the demo's are August's.
      await panel.getByRole('button', { name: 'Close', exact: true }).click();
      const form = await openAddSpending(page);
      await form.getByLabel('When').fill('2026-08-20');
      await expect(form.getByRole('group', { name: 'Which envelope?' })).toBeVisible();
      await expect(form.getByRole('radio', { name: /^Eating Out · .+ left$/ })).toBeVisible();
      await ui.shot(`money-flow-record-with-envelope-${theme}`);
      ui.noErrors();
    });

    test('renders on a phone without anything running off the side', async ({ page, ui }) => {
      await page.setViewportSize({ width: 390, height: 844 });

      await openLedger(page);
      await expect(ledgerRow(page, 'Fairview Lettings').getByText('Paid Rent bill')).toBeVisible();
      await ui.shot(`money-flow-ledger-phone-${theme}`);
      await ui.noOverflow();

      await page.goto('/budget');
      await page.getByRole('button', { name: /^Groceries, / }).click();
      await page
        .getByRole('dialog', { name: 'Groceries' })
        .getByRole('button', { name: 'Log spend' })
        .click();
      await expect(
        page.getByRole('dialog', { name: /Log spend in Groceries/ }).getByLabel('Paid with'),
      ).toBeVisible();
      await ui.shot(`money-flow-paid-with-phone-${theme}`);
      await ui.noOverflow();

      await page.goto('/bills');
      await openPaid(page);
      const paidFrom = page.getByRole('link', {
        name: 'Paid from Everyday Checking',
        includeHidden: true,
      });
      await page
        .locator('li.occurrence')
        .filter({ has: paidFrom })
        .first()
        .locator('summary')
        .first()
        .click();
      await expect(
        page.getByRole('link', { name: 'Paid from Everyday Checking' }).first(),
      ).toBeVisible();
      await ui.shot(`money-flow-bills-phone-${theme}`);
      await ui.noOverflow();
      ui.noErrors();
    });
  });
}

test.describe('money flow, as a viewer', () => {
  test.beforeEach(async ({ page }) => {
    await mockApi(page, { session: 'viewer' });
  });

  test('a viewer sees what paid what and can put nothing anywhere', async ({ page, ui }) => {
    await openLedger(page);

    await expect(ledgerRow(page, 'Fairview Lettings').getByText('Paid Rent bill')).toBeVisible();
    const panel = await openRow(page, 'Corner Kitchen');
    // The row is there as a fact, and is not a button.
    await expect(panel.getByText('Put in an envelope')).toBeVisible();
    await expect(panelRow(panel, 'Put in an envelope')).toHaveCount(0);
    await expect(page.getByRole('button', { name: 'Put in envelope' })).toHaveCount(0);
    ui.noErrors();
  });
});
