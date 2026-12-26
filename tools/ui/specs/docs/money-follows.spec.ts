import type { Page } from '@playwright/test';
import { expect, test } from '../../helpers/doc-capture.js';
import { mockApi, type MockOptions } from '../../helpers/mock-api.js';

/**
 * Screens for "Money that moves, everything follows" (#176): the log-a-payment sheet marking its
 * bill, saying the bank already recorded a payment, and asking "Is this the Sep 5, 2026 payment?";
 * and Needs you's two new questions. With `moneyFollows: 'demo'` (fixtures/money-follows.ts) the
 * bank has already paid the Car loan's August bill. The frozen day is 20 August 2026.
 */

const FROZEN = new Date('2026-08-20T12:00:00Z');

async function open(page: Page, path: string, options: MockOptions = {}): Promise<void> {
  await page.setViewportSize({ width: 1280, height: 720 });
  await mockApi(page, { session: 'owner', ...options });
  await page.clock.setFixedTime(FROZEN);
  await page.goto(path);
}

async function logAPayment(page: Page) {
  await page.getByRole('button', { name: 'Log a payment' }).first().click();
  const dialog = page.getByRole('dialog');
  await expect(dialog.locator('.preview')).toContainText('principal');
  return dialog;
}

test('@doc a payment from checking marks its bill paid (#176)', async ({ page, doc }) => {
  doc.guide('keep-a-loan-your-bank-cant-sync');
  await open(page, '/debt-plan/deb-0002');
  const dialog = await logAPayment(page);
  await dialog.getByLabel('Paid from').selectOption({ label: 'Everyday Checking' });
  await expect(dialog.getByLabel('Take it out of Everyday Checking')).toBeChecked();
  const marks = dialog.getByText('This also marks its bill paid for Aug 5, 2026.');
  await expect(marks).toBeVisible();
  await marks.scrollIntoViewIfNeeded();
  await doc.capture(
    'log-from-checking',
    'The Log a payment to Car loan window: Paid from set to Everyday Checking, Take it out of Everyday Checking ticked, and under it the line This also marks its bill paid for Aug 5, 2026.',
    { focus: dialog, highlight: marks, step: 5 },
  );
});

test('@doc the bank already recorded this payment (#176)', async ({ page, doc }) => {
  doc.guide('log-a-debt-payment');
  await open(page, '/debt-plan/deb-0002', { moneyFollows: 'demo' });
  const dialog = await logAPayment(page);
  await dialog.getByLabel('Date paid').fill('2026-08-06');
  const warning = dialog.locator('.field[role="status"]').filter({
    hasText: "This debt's bill already recorded",
  });
  await expect(warning).toBeVisible();
  await warning.scrollIntoViewIfNeeded();
  // Cropped to the warning: the split above it is the generated one for a month nothing paid yet.
  await doc.capture(
    'already-recorded',
    "Above Record it in the Log a payment to Car loan window: This debt's bill already recorded $342.00 for the Aug 5, 2026 payment, paid on Aug 5, 2026. On the next line: Tick “This is another payment” only if you really made a second payment. Under it, an unticked box, This is another payment.",
    { focus: warning },
  );
});

test('@doc is this the next payment (#176)', async ({ page, doc }) => {
  doc.guide('log-a-debt-payment');
  await open(page, '/debt-plan/deb-0002', { moneyFollows: 'demo' });
  const dialog = await logAPayment(page);
  const asked = dialog.getByRole('group', { name: 'Is this the Sep 5, 2026 payment?' });
  await expect(asked).toBeVisible();
  // Cropped to Date paid and the question, for the same reason as above.
  const field = dialog.locator('.field').filter({ has: page.getByLabel('Date paid') });
  await field.scrollIntoViewIfNeeded();
  await doc.capture(
    'is-this-the-payment',
    "Date paid set to 08/20/2026 in the Log a payment to Car loan window, and under it: Is this the Sep 5, 2026 payment?, with the buttons Yes and No, it's extra.",
    { focus: field },
  );
});

test('@doc needs you asks about an early payment and a card payment (#176)', async ({
  page,
  doc,
}) => {
  doc.guide('keep-a-loan-your-bank-cant-sync');
  await open(page, '/bank-connections/questions', { moneyFollows: 'demo', billMatches: 'demo' });
  const claim = page.getByRole('listitem').filter({
    hasText: 'Was your $342.00 payment on Jul 28, 2026 the Aug 5, 2026 payment for Car loan?',
  });
  await expect(claim).toBeVisible();
  await claim.scrollIntoViewIfNeeded();
  await doc.capture(
    'needs-you-early',
    'Needs you asking Was your $342.00 payment on Jul 28, 2026 the Aug 5, 2026 payment for Car loan?, about Car payment, $342.00 from your bank on Aug 5, 2026, with Yes, that was it and No, this is another one.',
    { focus: claim },
  );

  // Yes says what it did, as Same one does, with Undo.
  await claim.getByRole('button', { name: 'Yes, that was it' }).click();
  const counted = page.getByRole('status').filter({
    hasText: 'Counted as the Aug 5, 2026 payment.',
  });
  await expect(counted).toBeVisible();
  await doc.capture(
    'needs-you-counted',
    'Counted as the Aug 5, 2026 payment., with an Undo button, at the top of Needs you.',
    { focus: counted },
  );

  doc.guide('pay-a-card');
  const card = page.getByRole('listitem').filter({ hasText: 'Was this a payment to Travel Card?' });
  await expect(card).toBeVisible();
  await card.scrollIntoViewIfNeeded();
  await doc.capture(
    'was-this-a-payment',
    'Needs you asking Was this a payment to Travel Card?, about TRAVEL CARD ONLINE PMT, $150.00 from Everyday Checking on Aug 14, 2026, with Yes, it paid Travel Card and No.',
    { focus: card },
  );

  await card.getByRole('button', { name: 'Yes, it paid Travel Card' }).click();
  const recorded = page.getByRole('status').filter({
    hasText: 'Recorded as a payment to Travel Card.',
  });
  await expect(recorded).toBeVisible();
  await doc.capture(
    'was-a-payment-recorded',
    'Recorded as a payment to Travel Card., with an Undo button, at the top of Needs you.',
    { focus: recorded },
  );
});

test('@doc Mark paid on a bill a card pays points at Pay a card (#176)', async ({ page, doc }) => {
  doc.guide('mark-a-bill-paid');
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
  await page
    .getByRole('region', { name: 'Your bills' })
    .getByRole('listitem')
    .filter({ hasText: 'Travel Card payment' })
    .first()
    .getByRole('button', { name: /Mark paid/ })
    .first()
    .click();
  const dialog = page.getByRole('dialog');
  await expect(dialog.getByRole('button', { name: 'Pay a card' })).toBeVisible();
  await doc.capture(
    'pays-a-card',
    'The Mark Travel Card payment paid window: $200.00, due Aug 18, 2026, then This bill pays Travel Card. Use Pay a card, so its purchases are settled., and the buttons Pay a card, Use a transaction already recorded and Cancel.',
    { focus: dialog },
  );
});

test('@doc needs you asks to record a held bank payment (#176)', async ({ page, doc }) => {
  doc.guide('keep-a-loan-your-bank-cant-sync');
  await open(page, '/bank-connections/questions', { billMatches: 'demo', heldAsks: 'demo' });
  const held = page.getByRole('listitem').filter({
    hasText: 'Your bank paid Car payment $342.00 on Aug 5, 2026. Record it on Car loan?',
  });
  await expect(held).toBeVisible();
  await held.scrollIntoViewIfNeeded();
  await doc.capture(
    'needs-you-held',
    "Needs you asking Your bank paid Car payment $342.00 on Aug 5, 2026. Record it on Car loan?, saying Recording it pays Car loan down. Your accounts don't change., with Yes, record it and No, leave the debt as is.",
    { focus: held },
  );

  // Yes says where it recorded it, with Undo.
  await held.getByRole('button', { name: 'Yes, record it' }).click();
  const recorded = page.getByRole('status').filter({ hasText: 'Recorded on Car loan.' });
  await expect(recorded).toBeVisible();
  await doc.capture(
    'needs-you-held-recorded',
    'Recorded on Car loan., with an Undo button, at the top of Needs you.',
    { focus: recorded },
  );
});
