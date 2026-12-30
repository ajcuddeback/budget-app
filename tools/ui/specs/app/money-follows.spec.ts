import type { Page } from '@playwright/test';
import { mockApi, type MockOptions } from '../../helpers/mock-api.js';
import { expect, test } from '../../helpers/ui-test.js';

/**
 * The screens "Money that moves, everything follows" (#176) added, in both themes (each project
 * gives both widths): the log-a-payment sheet marking its bill, saying the bank already recorded a
 * payment, asking "Is this the Sep 5, 2026 payment?"; Needs you's early-payment and card-payment
 * questions, each Yes saying what it did with an Undo; and Mark paid on a bill whose debt is held at
 * a card, which points at Pay a card instead of recording from an account. The story is
 * `fixtures/money-follows.ts`; the frozen day is 20 August 2026.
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
      // The two answers sit together on one line, at a phone's width too.
      const no = asked.getByRole('button', { name: "No, it's extra" });
      const [yesBox, noBox] = [await yes.boundingBox(), await no.boundingBox()];
      expect(Math.abs((yesBox?.y ?? 0) - (noBox?.y ?? 100))).toBeLessThan(2);
      await ui.shot(`money-follows-is-this-the-payment-${theme}`);
      expect(await ui.a11y(`log a payment, is this the payment, ${theme}`)).toBe(0);
      await ui.noOverflow();
      ui.noErrors();
    });

    test('a payment near two open bill dates asks which it is for (0.8.3)', async ({
      page,
      ui,
    }) => {
      await open(page, '/debt-plan/deb-0002');
      // The demo's bill is monthly, so two open dates near one payment are answered here, in the
      // preview's own shape: the claim is decided as the payment is written, so the sheet asks.
      await page.route(
        (url) => url.pathname === '/api/debts/deb-0002/payments/preview',
        (route) =>
          route.fulfill({
            status: 200,
            contentType: 'application/json',
            body: JSON.stringify({
              currency: 'USD',
              interest: '56.8000',
              principal: '285.2000',
              balanceBefore: '10650.0000',
              balanceAfter: '10364.8000',
              monthInterest: 'CARRIED',
              interestMonth: '2026-08',
              billDatesDue: [],
              paidByItsBill: null,
              possibleDueDate: null,
              billDatesNear: ['2026-08-21', '2026-08-14'],
            }),
          }),
      );
      const dialog = await logAPayment(page);
      const which = dialog.getByLabel('Which bill date is this for?');
      await expect(which).toBeVisible();
      await which.selectOption({ label: 'Aug 14, 2026' });
      // Clear of the sheet's sticky actions, so the shot shows the answer.
      await which.evaluate((element) => element.scrollIntoView({ block: 'center' }));
      await ui.shot(`money-follows-which-bill-date-${theme}`);
      expect(await ui.a11y(`log a payment, which bill date, ${theme}`)).toBe(0);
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

      // No blank band above the first question: the lede, then the first card.
      const lede = await page
        .getByText("Only what Nightjar Budget couldn't be sure about. One tap each.")
        .boundingBox();
      const first = await page.locator('section.card').first().boundingBox();
      expect((first?.y ?? 999) - ((lede?.y ?? 0) + (lede?.height ?? 0))).toBeLessThan(50);

      // Yes says what it did, as Same one does, and Undo takes back only that.
      await claim.getByRole('button', { name: 'Yes, that was it' }).click();
      await expect(claim).toHaveCount(0);
      const said = page
        .getByRole('status')
        .filter({ hasText: 'Counted as the Aug 5, 2026 payment.' });
      await expect(said).toBeVisible();
      await ui.shot(`money-follows-claim-answered-${theme}`);
      await said.getByRole('button', { name: 'Undo' }).click();
      await expect(page.getByRole('status').filter({ hasText: 'Undone.' })).toBeVisible();
      await expect(claim).toBeVisible();

      await card.getByRole('button', { name: 'Yes, it paid Travel Card' }).click();
      await expect(card).toHaveCount(0);
      await expect(
        page.getByRole('status').filter({ hasText: 'Recorded as a payment to Travel Card.' }),
      ).toBeVisible();
      await ui.shot(`money-follows-needs-you-answered-${theme}`);
      expect(await ui.a11y(`needs you, answered, ${theme}`)).toBe(0);
      await ui.noOverflow();
      await page
        .getByRole('status')
        .filter({ hasText: 'Recorded as a payment to Travel Card.' })
        .getByRole('button', { name: 'Undo' })
        .click();
      await expect(card).toBeVisible();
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

      // Yes says where it recorded it, with Undo, which deletes that payment and says the date
      // is not asked about again.
      await held.getByRole('button', { name: 'Yes, record it' }).click();
      await expect(held).toHaveCount(0);
      const said = page.getByRole('status').filter({ hasText: 'Recorded on Car loan.' });
      await expect(said).toBeVisible();
      await ui.shot(`money-follows-needs-you-held-recorded-${theme}`);
      expect(await ui.a11y(`needs you, held payment recorded, ${theme}`)).toBe(0);
      await said.getByRole('button', { name: 'Undo' }).click();
      await expect(
        page
          .getByRole('status')
          .filter({ hasText: "Undone. Nightjar Budget won't ask about this payment again." }),
      ).toBeVisible();
      await expect(held).toHaveCount(0);
      ui.noErrors();
    });

    test('No to the held question says it was left, with no Undo', async ({ page, ui }) => {
      await open(page, '/bank-connections/questions', { billMatches: 'demo', heldAsks: 'demo' });
      const held = page
        .getByRole('listitem')
        .filter({ hasText: 'Your bank paid Car payment $342.00 on Aug 5, 2026.' });
      await held.getByRole('button', { name: 'No, leave the debt as is' }).click();
      const said = page.getByRole('status').filter({ hasText: 'Left as it is.' });
      await expect(said).toBeVisible();
      await expect(said.getByRole('button', { name: 'Undo' })).toHaveCount(0);
      ui.noErrors();
    });

    test('the check-in shows the same questions', async ({ page, ui }) => {
      await open(page, '/check-in', { moneyFollows: 'demo', billMatches: 'demo' });
      const claim = page.getByRole('listitem').filter({ hasText: 'payment for Car loan?' });
      await expect(claim).toBeVisible();
      // No blank band between "Needs you" and its first question.
      const heading = await page.getByRole('heading', { name: 'Needs you' }).first().boundingBox();
      const first = await page.getByText('Phone: $184.60 on Aug 19, 2026').boundingBox();
      expect((first?.y ?? 999) - ((heading?.y ?? 0) + (heading?.height ?? 0))).toBeLessThan(50);
      await claim.scrollIntoViewIfNeeded();
      await ui.shot(`money-follows-check-in-${theme}`);
      expect(await ui.a11y(`check-in, early payment question, ${theme}`)).toBe(0);
      await ui.noOverflow();
      ui.noErrors();
    });

    test('Mark paid on a bill whose debt is held at a card points at Pay a card', async ({
      page,
      ui,
    }) => {
      await open(page, '/bills?period=2026-08', {
        payACard: 'demo',
        // The Visa, which the Travel Card payment bill pays, is held at the Travel Card.
        adjustDebts: (debts) => {
          const visa = debts.find((debt) => debt['id'] === 'deb-0001');
          if (visa) visa['accountId'] = 'acc-0003';
        },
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
      // No account to record from, which the server would refuse: the card, and Pay a card.
      await expect(
        dialog.getByText(
          'This bill pays Travel Card. Use Pay a card, so its purchases are settled.',
        ),
      ).toBeVisible();
      await expect(dialog.getByLabel('Paid from')).toHaveCount(0);
      await expect(dialog.getByRole('button', { name: 'Record it' })).toHaveCount(0);
      await expect(dialog.getByText('Also record this against')).toHaveCount(0);
      // Linking a transaction already recorded still marks it paid without recording money.
      await expect(
        dialog.getByRole('button', { name: 'Use a transaction already recorded' }),
      ).toBeEnabled();
      await ui.shot(`money-follows-card-bill-mark-paid-${theme}`);
      expect(await ui.a11y(`mark paid, card-held debt, ${theme}`)).toBe(0);
      await ui.noOverflow();

      await dialog.getByRole('button', { name: 'Pay a card' }).click();
      const pay = page.getByRole('dialog', { name: 'Pay a card' });
      await expect(pay).toBeVisible();
      await expect(pay.getByLabel('Card', { exact: true }).first()).toHaveValue('acc-0003');
      await ui.shot(`money-follows-card-bill-pay-a-card-${theme}`);
      ui.noErrors();
    });
  });
}
