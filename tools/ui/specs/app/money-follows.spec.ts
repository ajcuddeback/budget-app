import type { Page } from '@playwright/test';
import { mockApi, type MockOptions } from '../../helpers/mock-api.js';
import { expect, test } from '../../helpers/ui-test.js';

/**
 * The screens "Money that moves, everything follows" (#176) added, in both themes (each project
 * gives both widths): the log-a-payment sheet marking its bill, saying the bank already recorded a
 * payment, asking "Is this the Sep 5, 2026 payment?"; Needs you's early-payment and card-payment
 * questions; and Mark paid on a bill whose debt is held at a card, where no debt box is offered.
 * The story is `fixtures/money-follows.ts`; the frozen day is 20 August 2026.
 */

const FROZEN = new Date('2026-08-20T12:00:00Z');

for (const theme of ['light', 'dark'] as const) {
  test.describe(`money follows, ${theme}`, () => {
    async function open(page: Page, path: string, options: MockOptions = {}): Promise<void> {
      await page.addInitScript((chosen) => localStorage.setItem('budget-owl.theme', chosen), theme);
      await mockApi(page, { session: 'owner', ...options });
      await page.clock.setFixedTime(FROZEN);
      await page.goto(path);
      await expect(page.locator('html')).toHaveAttribute('data-theme', theme);
    }

    async function logAPayment(page: Page) {
      await page.getByRole('button', { name: 'Log a payment' }).first().click();
      const dialog = page.getByRole('dialog');
      await expect(dialog.locator('.preview')).toContainText('principal');
      return dialog;
    }

    test('a payment from checking says it marks its bill', async ({ page, ui }) => {
      await open(page, '/debt-plan/deb-0002');
      const dialog = await logAPayment(page);
      await dialog.getByLabel('Paid from').selectOption({ label: 'Everyday Checking' });
      const marks = dialog.getByText('This also marks its bill paid for Aug 5, 2026.');
      await expect(marks).toBeVisible();
      await marks.scrollIntoViewIfNeeded();
      await ui.shot(`money-follows-bill-answered-${theme}`);
      expect(await ui.a11y(`log a payment, marks its bill, ${theme}`)).toBe(0);
      await ui.noOverflow();
      ui.noErrors();
    });

    test('the bank already recorded it: says so, and asks for the box', async ({ page, ui }) => {
      await open(page, '/debt-plan/deb-0002', { moneyFollows: 'demo' });
      const dialog = await logAPayment(page);
      await dialog.getByLabel('Date paid').fill('2026-08-06');
      await expect(dialog.getByText("This debt's bill already recorded $342.00")).toBeVisible();
      await dialog.getByRole('button', { name: 'Record it' }).click();
      const missing = dialog.getByText('Tick this to record a second payment this month.');
      await expect(missing).toBeVisible();
      await missing.scrollIntoViewIfNeeded();
      await ui.shot(`money-follows-already-recorded-${theme}`);
      expect(await ui.a11y(`log a payment, already recorded, ${theme}`)).toBe(0);
      await ui.noOverflow();
      ui.noErrors();
    });

    test('a payment near no bill date asks which it is', async ({ page, ui }) => {
      await open(page, '/debt-plan/deb-0002', { moneyFollows: 'demo' });
      const dialog = await logAPayment(page);
      const asked = dialog.getByRole('group', { name: 'Is this the Sep 5, 2026 payment?' });
      await expect(asked).toBeVisible();
      const yes = asked.getByRole('button', { name: 'Yes' });
      await yes.click();
      await expect(yes).toHaveAttribute('aria-pressed', 'true');
      await ui.shot(`money-follows-is-this-the-payment-${theme}`);
      expect(await ui.a11y(`log a payment, is this the payment, ${theme}`)).toBe(0);
      await ui.noOverflow();
      ui.noErrors();
    });

    test('needs you asks about an early payment and a card payment', async ({ page, ui }) => {
      await open(page, '/bank-connections/questions', {
        moneyFollows: 'demo',
        billMatches: 'demo',
      });
      const claim = page.getByRole('listitem').filter({ hasText: 'payment for Car loan?' });
      const card = page
        .getByRole('listitem')
        .filter({ hasText: 'Was this a payment to Travel Card?' });
      await expect(claim).toBeVisible();
      await expect(card).toBeVisible();
      await card.scrollIntoViewIfNeeded();
      await ui.shot(`money-follows-needs-you-${theme}`);
      expect(await ui.a11y(`needs you, early and card payments, ${theme}`)).toBe(0);
      await ui.noOverflow();

      await claim.getByRole('button', { name: 'Yes, that was it' }).click();
      await expect(claim).toHaveCount(0);
      await card.getByRole('button', { name: 'Yes, it paid Travel Card' }).click();
      await expect(card).toHaveCount(0);
      await ui.shot(`money-follows-needs-you-answered-${theme}`);
      ui.noErrors();
    });

    test('needs you asks to record a held bank payment', async ({ page, ui }) => {
      await open(page, '/bank-connections/questions', { billMatches: 'demo', heldAsks: 'demo' });
      const held = page
        .getByRole('listitem')
        .filter({ hasText: 'Your bank paid Car payment $342.00 on Aug 5, 2026.' });
      await expect(held).toContainText('Record it on Car loan?');
      await expect(held.getByRole('button', { name: 'No, leave the debt as is' })).toBeVisible();
      await held.scrollIntoViewIfNeeded();
      await ui.shot(`money-follows-needs-you-held-${theme}`);
      expect(await ui.a11y(`needs you, held bank payment, ${theme}`)).toBe(0);
      await ui.noOverflow();

      await held.getByRole('button', { name: 'Yes, record it' }).click();
      await expect(held).toHaveCount(0);
      ui.noErrors();
    });

    test('the check-in shows the same questions', async ({ page, ui }) => {
      await open(page, '/check-in', { moneyFollows: 'demo', billMatches: 'demo' });
      const claim = page.getByRole('listitem').filter({ hasText: 'payment for Car loan?' });
      await expect(claim).toBeVisible();
      await claim.scrollIntoViewIfNeeded();
      await ui.shot(`money-follows-check-in-${theme}`);
      expect(await ui.a11y(`check-in, early payment question, ${theme}`)).toBe(0);
      await ui.noOverflow();
      ui.noErrors();
    });

    test('Mark paid on a bill whose debt is held at a card offers no debt box', async ({
      page,
      ui,
    }) => {
      await open(page, '/bills?period=2026-08', {
        payACard: 'demo',
        adjustBills: (bills) => {
          const card = bills.find((bill) => bill['id'] === 'bil-9101');
          if (!card) return;
          card['debtPrompt'] = false;
          card['occurrences'] = (card['occurrences'] as Record<string, unknown>[]).map((one) => ({
            ...one,
            status: 'DUE',
            actualAmount: null,
            paidDate: null,
            recorded: false,
            statusSource: null,
            paidByCardPayment: null,
          }));
        },
      });
      const row = page
        .getByRole('region', { name: 'Your bills' })
        .getByRole('listitem')
        .filter({ hasText: 'Travel Card payment' })
        .first();
      await row
        .getByRole('button', { name: /Mark paid/ })
        .first()
        .click();
      const dialog = page.getByRole('dialog');
      await expect(dialog).toContainText('Travel Card payment');
      await dialog.getByLabel('Paid from').selectOption({ label: 'Everyday Checking' });
      await expect(dialog.getByText('Also record this against')).toHaveCount(0);
      await ui.shot(`money-follows-card-bill-mark-paid-${theme}`);
      expect(await ui.a11y(`mark paid, card-held debt, ${theme}`)).toBe(0);
      await ui.noOverflow();
      ui.noErrors();
    });
  });
}
