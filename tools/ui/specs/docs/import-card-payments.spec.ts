import type { Page } from '@playwright/test';
import { DEMO_IMPORT_BATCH } from '../../fixtures/demo-data.js';
import {
  DEMO_IMPORT_CARD_RULES,
  DEMO_IMPORT_PREVIEW_QUESTIONS,
} from '../../fixtures/import-cards.js';
import { expect, test } from '../../helpers/doc-capture.js';
import { mockApi } from '../../helpers/mock-api.js';

/**
 * Screens for import-card-payments: "This looks like one you typed", card payments in a checking
 * statement, a card's Import rules, and undo. Everything renders from the fixtures (ADR-0013).
 */

const OFX_FILE = {
  name: 'checking-august.qfx',
  mimeType: 'application/octet-stream',
  buffer: Buffer.from('OFXHEADER:100\n<OFX></OFX>\n'),
};

const FROZEN = new Date('2026-08-20T12:00:00Z');

const TRAVEL = { accountId: 'acc-0003', name: 'Travel Card', lastFour: '8820' };
const PAIR_WITH = { transactionId: 'txn-0099', date: '2026-08-25' };

/** The checking statement, with row 11 already on the Travel Card's own statement. */
const PREVIEW_WITH_PAIR = {
  ...DEMO_IMPORT_PREVIEW_QUESTIONS,
  cardPayments: [
    {
      ...DEMO_IMPORT_PREVIEW_QUESTIONS.cardPayments[0],
      cardPayment: {
        ...DEMO_IMPORT_PREVIEW_QUESTIONS.cardPayments[0].cardPayment,
        cards: [{ ...TRAVEL, pairWith: PAIR_WITH }, DEMO_IMPORT_PREVIEW_QUESTIONS.cardPayments[0].cardPayment.cards[1]],
      },
    },
    DEMO_IMPORT_PREVIEW_QUESTIONS.cardPayments[1],
  ],
};

/** The Travel Card's own statement: a payment in, matching one from checking. */
const PREVIEW_CARD_SIDE = {
  ...DEMO_IMPORT_PREVIEW_QUESTIONS,
  counts: { read: 3, new: 3, duplicate: 0, suspected: 0, unreadable: 0, zero: 0 },
  attention: [],
  cardPaymentsTruncated: false,
  cardPayments: [
    {
      row: 2,
      date: '2026-08-26',
      amount: '300.00',
      payeeName: 'PAYMENT THANK YOU',
      cardPayment: {
        side: 'CARD',
        suggested: null,
        why: null,
        cards: [],
        pairWith: {
          transactionId: 'txn-0098',
          date: '2026-08-26',
          accountId: 'acc-0001',
          accountName: 'Everyday Checking',
        },
      },
    },
  ],
};

test.beforeEach(async ({ page }) => {
  await page.setViewportSize({ width: 1280, height: 720 });
  await page.clock.setFixedTime(FROZEN);
  await mockApi(page, { session: 'owner' });
});

async function preview(page: Page, json: unknown, account: string): Promise<void> {
  await page.route('**/api/imports/preview', (route) => route.fulfill({ status: 200, json }));
  await page.goto('/import');
  await page.getByLabel('Account').selectOption({ label: account });
  await page.getByLabel('Statement file').setInputFiles(OFX_FILE);
  await page.getByRole('button', { name: 'Preview the import' }).click();
}

test('@doc import cards: same one, card payments and undo', async ({ page, doc }) => {
  doc.guide('import-card-payments');
  await preview(page, DEMO_IMPORT_PREVIEW_QUESTIONS, 'Everyday Checking •4417');

  await doc.capture('cards-section', 'The Card payments section, with its note about answering.', {
    focus: page.getByTestId('import-cards'),
  });
  await doc.capture(
    'attention-section',
    'The Needs a look section, with its Same one? group.',
    { focus: page.locator('section[aria-labelledby="import-attention-heading"]') },
  );
  const same = page.getByTestId('same-one-3');
  await expect(same).toBeVisible();
  await doc.capture('same-one', 'The question for a likely match, with Same one, New one and Skip.', {
    focus: same,
  });
  const noSame = page.getByTestId('same-one-5');
  await doc.capture('no-same-one', 'A likely match with only New one and Skip.', { focus: noSame });
  await same.getByRole('radio', { name: 'Same one' }).check();
  await doc.capture('same-one-chosen', 'Same one chosen, with the note under it.', { focus: same });

  const suggested = page.getByTestId('card-question-11');
  await doc.capture('card-suggested', 'A card payment with the Travel Card chosen already.', {
    focus: suggested,
  });
  const pick = page.getByTestId('card-question-12');
  await doc.capture('card-choose', 'A card payment with no card chosen.', { focus: pick });
  await pick.getByRole('radio', { name: 'Split across cards' }).check();
  await pick.getByLabel('Amount for part 1').fill('100');
  await doc.capture('card-split', 'Split across cards, with an amount short.', { focus: pick });
  await pick.getByLabel('Amount for part 2').fill('50');
  await doc.capture('card-split-done', 'Split across cards, adding up.', { focus: pick });

  const confirm = page.getByRole('button', { name: /^Import \d+ transactions/ });
  await expect(confirm).toBeEnabled();
  await doc.capture('confirm', 'The import button at the bottom of the preview.', {
    highlight: confirm,
  });
  await page.route('**/api/imports', (route) =>
    route.request().method() === 'POST'
      ? route.fulfill({ status: 201, json: { ...DEMO_IMPORT_BATCH, adopted: 1, cardPayments: 2 } })
      : route.fallback(),
  );
  await confirm.click();
  await expect(page.getByTestId('done-cards')).toBeVisible();
  await expect(page.getByTestId('done-adopted')).toBeVisible();

  await page.route('**/api/imports/*', (route) =>
    route.request().method() === 'DELETE'
      ? route.fulfill({
          status: 409,
          contentType: 'application/problem+json',
          json: { status: 409, code: 'import-undo-blocked', title: 'Blocked' },
        })
      : route.fallback(),
  );
  await page.getByRole('button', { name: 'Undo this import' }).click();
  await page
    .getByRole('dialog', { name: 'Undo this import?' })
    .getByRole('button', { name: 'Undo this import' })
    .click();
  await expect(page.getByTestId('undo-blocked').first()).toBeVisible();
  await doc.capture('undo-blocked', 'The message when an import cannot be undone.', {
    focus: page.getByTestId('undo-blocked').first(),
  });
});

test('@doc import cards: a payment already on the card', async ({ page, doc }) => {
  doc.guide('import-card-payments');
  await preview(page, PREVIEW_WITH_PAIR, 'Everyday Checking •4417');
  const q = page.getByTestId('card-question-11');
  await expect(q).toBeVisible();
  await doc.capture('pair-bank', 'A card payment that is already on the card.', { focus: q });

  await page.goto('/import');
  await page.route('**/api/imports/preview', (route) =>
    route.fulfill({ status: 200, json: PREVIEW_CARD_SIDE }),
  );
  await page.getByLabel('Account').selectOption('acc-0003');
  await page.getByLabel('Statement file').setInputFiles(OFX_FILE);
  await page.getByRole('button', { name: 'Preview the import' }).click();
  const side = page.getByTestId('card-question-2');
  await expect(side).toBeVisible();
  await doc.capture('same-payment', 'The card statement asks Same payment.', { focus: side });
});

test('@doc import cards: a card’s import rules', async ({ page, doc }) => {
  doc.guide('import-card-payments');
  let rules: unknown[] = [...DEMO_IMPORT_CARD_RULES];
  await page.route('**/api/accounts/acc-0003/import-card-rules**', (route) => {
    if (route.request().method() === 'DELETE') {
      const id = route.request().url().split('/').pop();
      rules = rules.filter((rule) => (rule as { id: string }).id !== id);
      return route.fulfill({ status: 204 });
    }
    return route.fulfill({
      status: 200,
      json: { content: rules, page: 0, size: 50, totalElements: rules.length, totalPages: 1 },
    });
  });
  await page.goto('/accounts/acc-0003/card');
  const section = page.getByTestId('card-rules');
  await expect(section).toContainText('TRAVEL CARD EPAYMENT');
  await doc.capture('rules', 'The Import rules section of a card.', { focus: section });
  await section.getByRole('button', { name: /Remove TRAVEL CARD EPAYMENT/ }).click();
  await expect(section).not.toContainText('TRAVEL CARD EPAYMENT');
  await doc.capture('rules-removed', 'One rule left after removing one.', { focus: section });
  await section.getByRole('button', { name: /Remove ONLINE PMT/ }).click();
  await expect(page.getByTestId('card-rules-empty')).toBeVisible();
  await doc.capture('rules-empty', 'No rules left.', { focus: section });
});
